import io, hashlib, json
from urllib.parse import parse_qs, urlsplit
from unittest import TestCase
from private_release_custody import Custody, CustodyError, ROOT, REPO, REPO_ID
class Fake:
    def __init__(self, fail=None):
        self.calls=[]; self.fail=fail; self.asset=b""; self.tag=""
    def __call__(self,m,h,p,t,b,c,s,binary):
        self.calls.append((m,h,p,bool(t),binary))
        if p==ROOT:
            return (404,None,b"") if not t else (200,None,{"id":99 if self.fail=="id" else REPO_ID,"full_name":REPO,"private":self.fail!="public","visibility":"private","default_branch":"main","has_pages":False})
        if p.endswith("/branches/main"): return 200,None,{}
        if "/git/ref/tags/" in p or "/releases/tags/" in p:return (200,None,{}) if self.fail=="tag" else (404,None,b"")
        if "releases?per_page=" in p:return 200,None,[{"tag_name":"qa-rotate-"+"a"*40+"-12-1"}] if self.fail=="draft" else []
        if m=="POST" and p.endswith("/releases"):
            self.tag=json.loads(b)["tag_name"]; return 201,None,{"id":1,"draft":True,"tag_name":self.tag}
        if p.endswith("/releases/1"):
            return (404,None,b"") if not t else (200,None,{"draft":True,"tag_name":self.tag,"html_url":"https://github.com/"+REPO+"/releases/tag/untagged-x"})
        if m=="POST" and "/assets?" in p:
            self.asset=b.read(); return 201,None,{"id":2,"name":parse_qs(urlsplit(p).query)["name"][0],"size":len(self.asset),"state":"uploaded"}
        if p.endswith("/releases/assets/2"):
            if not t:return (302,None,None) if self.fail=="anon" else (404,None,b"")
            if self.fail=="evil_redirect":return 302,"https://evil.example/x",None
            if self.fail=="redirect":return 302,"https://release-assets.githubusercontent.com/private?sig=example",None
            return 200,None,(len(self.asset), "0"*64 if self.fail=="corrupt" else hashlib.sha256(self.asset).hexdigest())
        if h=="release-assets.githubusercontent.com":
            assert t is None
            return 200,None,(len(self.asset),hashlib.sha256(self.asset).hexdigest())
        raise AssertionError((m,h,p))
class Tests(TestCase):
    def run_delivery(self, fake, **kw):
        raw=b"synthetic"; args=dict(app="rotate", sha="a"*40, run="12",attempt="1",file=io.BytesIO(raw),name="rotate-qa.zip",size=len(raw),hexdigest=hashlib.sha256(raw).hexdigest());args.update(kw)
        return Custody("fake",fake).deliver(**args)
    def test_direct_and_redirect(self):
        for mode in [None,"redirect"]:
            f=Fake(mode); r=self.run_delivery(f)
            self.assertTrue(r["private_draft"]); self.assertEqual(len([c for c in f.calls if c[0]=="POST"]),2)
    def test_fail_before_write(self):
        for mode in ["id","public","tag","draft"]:
            f=Fake(mode)
            with self.assertRaises(CustodyError):self.run_delivery(f)
            self.assertFalse(any(c[0]=="POST" for c in f.calls))
    def test_local_hash(self):
        f=Fake()
        with self.assertRaises(CustodyError):self.run_delivery(f,hexdigest="0"*64)
        self.assertEqual(f.calls,[])
    def test_bad_readback(self):
        for mode in ["anon","corrupt","evil_redirect"]:
            f=Fake(mode)
            with self.assertRaises(CustodyError):self.run_delivery(f)
            self.assertEqual(len([c for c in f.calls if c[0]=="POST"]),2)
            self.assertFalse(any(x[0] in {"DELETE","PATCH","PUT"} for x in f.calls))
    def test_missing_token(self):
        with self.assertRaises(CustodyError):Custody("",Fake())

class BundleTests(TestCase):
    def bundled(self, *, extra=False, corrupt=False, wrong_sha=False):
        from zipfile import ZipFile
        raw=io.BytesIO()
        a=b"synthetic APK"; b=b"synthetic AAB"
        with ZipFile(raw,"w") as z:
            z.writestr("a.apk", a)
            z.writestr("b.aab", b)
            z.writestr("SHA256SUMS.txt", ("0"*64 if corrupt else hashlib.sha256(a).hexdigest())+"  a.apk\n"+hashlib.sha256(b).hexdigest()+"  b.aab\n")
            z.writestr("BUILD_IDENTITY.txt", "source_sha="+("b" if wrong_sha else "a")*40+"\n")
            if extra: z.writestr("secret.jks", b"synthetic secret")
        raw.seek(0)
        return raw
    def test_strict_bundle(self):
        from private_release_custody import verify_bundle_zip
        verify_bundle_zip(self.bundled(), "a"*40)
        for kwargs in ({"extra":True},{"corrupt":True},{"wrong_sha":True}):
            with self.assertRaises(CustodyError):
                verify_bundle_zip(self.bundled(**kwargs), "a"*40)


class PlayUploadTests(TestCase):
    def capsule(self, change=None, *, extra=None, bad_hash=False, duplicate=False):
        from zipfile import ZipFile
        from private_release_custody import PLAY_AAB
        raw=io.BytesIO()
        binary=b"synthetic AAB fixture (not signed)"
        identity=dict(source_sha="a"*40, signing_lane="PLAY_UPLOAD",
                      upload_cert_sha256="b"*64, store_uploaded="false",
                      version_code="8", application_id="com.riccardopinato.tabletopalarm",
                      workflow="Tabletop PLAY_UPLOAD", run_id="12", run_attempt="1")
        if change: identity.update(change)
        receipt="".join(k+"="+v+"\n" for k,v in identity.items())
        if duplicate: receipt+="source_sha="+"a"*40+"\n"
        with ZipFile(raw,"w") as z:
            z.writestr(PLAY_AAB,binary)
            z.writestr("SHA256SUMS.txt",("0"*64 if bad_hash else hashlib.sha256(binary).hexdigest())+"  "+PLAY_AAB+"\n")
            z.writestr("BUILD_IDENTITY.txt",receipt)
            if extra: z.writestr(extra,b"synthetic")
        raw.seek(0)
        return raw
    def delivery(self, fake, raw=None, **kw):
        raw=raw or self.capsule()
        b=raw.getvalue()
        args=dict(app="tabletop", sha="a"*40, run="12", attempt="1",
                  file=raw,name="tabletop-play-upload.zip",size=len(b),
                  hexdigest=hashlib.sha256(b).hexdigest(),lane="play-upload",
                  workflow="Tabletop PLAY_UPLOAD")
        args.update(kw)
        return Custody("fake",fake).deliver(**args)
    def test_strict_valid_commercial_capsule_and_readback(self):
        for mode in [None,"redirect"]:
            f=Fake(mode)
            result=self.delivery(f)
            self.assertTrue(result["private_draft"])
            self.assertFalse(result["store_uploaded"])
            self.assertEqual(result["lane"],"play-upload")
            self.assertEqual(result["build_identity"]["upload_cert_sha256"],"b"*64)
            self.assertEqual(f.tag,"play-upload-tabletop-"+"a"*40+"-12-1")
            self.assertEqual(len([c for c in f.calls if c[0]=="POST"]),2)
    def test_wrong_scope_no_remote_requests(self):
        for kwargs in ({"app":"rotate"},{"app":"framelab"},{"lane":"internal"},{"name":"tabletop-qa.zip"},
                       {"sha":"c"*40},{"run":"13"},{"attempt":"2"},{"workflow":"Other workflow"},
                       {"hexdigest":"0"*64}):
            f=Fake()
            with self.assertRaises(CustodyError):self.delivery(f,**kwargs)
            self.assertEqual(f.calls,[])
    def test_bad_receipts_or_extra_binary_no_remote_requests(self):
        for kwargs in (dict(change={"source_sha":"c"*40}),dict(change={"signing_lane":"QA"}),
                       dict(change={"upload_cert_sha256":"unknown"}),dict(change={"store_uploaded":"true"}),
                       dict(change={"application_id":"other.app"}),dict(change={"version_code":"0"}),
                       dict(change={"version_code":"9999999999"}),dict(change={"secret":"synthetic"}),
                       dict(change={"workflow":""}),dict(change={"run_id":"13"}),dict(change={"run_attempt":"2"}),
                       dict(extra="unexpected.apk"),dict(extra="secret.jks"),dict(bad_hash=True),dict(duplicate=True)):
            f=Fake()
            with self.assertRaises(CustodyError):self.delivery(f,self.capsule(**kwargs))
            self.assertEqual(f.calls,[])
    def test_canary_lane_separate(self):
        raw=io.BytesIO(b"App Factory synthetic private custody canary:"+b"a"*64+b"\n")
        f=Fake()
        r=self.delivery(f,raw,app="canary",canary=True,name="synthetic-play-upload-canary.txt")
        self.assertTrue(r["canary"])
        self.assertEqual(f.tag,"play-upload-canary-"+"a"*40+"-12-1")
        self.assertNotIn("build_identity",r)
        f=Fake()
        with self.assertRaises(CustodyError):
            self.delivery(f,self.capsule(),app="canary",canary=True,name="synthetic-play-upload-canary.txt")
        self.assertEqual(f.calls,[])
    def test_privacy_and_readback_fail_closed(self):
        for mode in ["public","id","tag","anon","corrupt","evil_redirect"]:
            f=Fake(mode)
            with self.assertRaises(CustodyError):self.delivery(f)
            self.assertFalse(any(c[0] in {"DELETE","PATCH","PUT"} for c in f.calls))
            self.assertEqual(len([c for c in f.calls if c[0]=="POST"]),0 if mode in ["public","id","tag"] else 2)


class UnsignedFake(Fake):
    def __init__(self, capsule, fail=None):
        super().__init__(fail)
        self.asset=capsule.getvalue()
        self.tag="play-unsigned-tabletop-"+"a"*40+"-12-1"
        self.metadata_reads=0
    def __call__(self,m,h,p,t,b,c,s,binary,sink=None):
        if p.endswith("/releases/1") and t:
            self.calls.append((m,h,p,bool(t),binary))
            self.metadata_reads+=1
            row={"id":2,"name":"tabletop-play-unsigned.zip","state":"uploaded","size":len(self.asset)}
            return 200,None,{"id":1,"draft":self.fail!="not_draft" and not(self.fail=="changed" and self.metadata_reads>1),
                             "tag_name":"wrong" if self.fail=="wrong_tag" else self.tag,
                             "assets":[dict(row,id=3)] if self.fail=="wrong_member" else [row],
                             "html_url":"https://github.com/"+REPO+"/releases/tag/untagged-x"}
        if p.endswith("/releases/assets/2") and t and not binary:
            self.calls.append((m,h,p,bool(t),binary))
            return 200,None,{"id":2,"name":"wrong.zip" if self.fail=="wrong_name" else "tabletop-play-unsigned.zip",
                             "state":"uploaded","size":len(self.asset)}
        if p.endswith("/releases/assets/2") and t and binary and sink is not None:
            self.calls.append((m,h,p,bool(t),binary))
            if self.fail=="redirect":
                return 302,"https://release-assets.githubusercontent.com/private?sig=example",None
            if self.fail=="evil_redirect":
                return 302,"https://evil.example/x",None
            raw=self.asset if self.fail!="corrupt" else b"corrupt"
            sink.write(raw)
            return 200,None,(len(raw),hashlib.sha256(raw).hexdigest())
        if h=="release-assets.githubusercontent.com" and sink is not None:
            self.calls.append((m,h,p,bool(t),binary))
            assert t is None
            sink.write(self.asset)
            return 200,None,(len(self.asset),hashlib.sha256(self.asset).hexdigest())
        return super().__call__(m,h,p,t,b,c,s,binary)

class UnsignedTests(TestCase):
    def capsule(self, change=None, *, extra=None):
        from zipfile import ZipFile
        from private_release_custody import UNSIGNED_AAB
        raw=io.BytesIO()
        binary=b"synthetic unsigned AAB"
        identity=dict(source_sha="a"*40, signing_lane="PLAY_UNSIGNED",
                      store_uploaded="false", version_code="8",
                      application_id="com.riccardopinato.tabletopalarm",
                      workflow="Tabletop PLAY_UPLOAD",run_id="12",run_attempt="1")
        if change: identity.update(change)
        with ZipFile(raw,"w") as z:
            z.writestr(UNSIGNED_AAB,binary)
            z.writestr("SHA256SUMS.txt",hashlib.sha256(binary).hexdigest()+"  "+UNSIGNED_AAB+"\n")
            z.writestr("BUILD_IDENTITY.txt","".join(k+"="+v+"\n" for k,v in identity.items()))
            if extra: z.writestr(extra,b"synthetic")
        raw.seek(0)
        return raw
    def test_strict_unsigned_upload(self):
        raw=self.capsule()
        data=raw.getvalue()
        # The existing private transfer protocol is reused unchanged.
        f=Fake()
        r=Custody("fake",f).deliver("tabletop","a"*40,"12","1",raw,"tabletop-play-unsigned.zip",
                                  len(data),hashlib.sha256(data).hexdigest(),lane="play-unsigned",
                                  workflow="Tabletop PLAY_UPLOAD")
        self.assertEqual(f.tag,"play-unsigned-tabletop-"+"a"*40+"-12-1")
        self.assertEqual(r["build_identity"]["signing_lane"],"PLAY_UNSIGNED")
        self.assertNotIn("upload_cert_sha256",r["build_identity"])
        self.assertFalse(r["store_uploaded"])
    def test_unsigned_canary_separate(self):
        raw=io.BytesIO(b"App Factory synthetic private custody canary:"+b"a"*64+b"\n")
        data=raw.getvalue(); f=Fake()
        r=Custody("fake",f).deliver("canary","a"*40,"12","1",raw,"synthetic-play-unsigned-canary.txt",
                                  len(data),hashlib.sha256(data).hexdigest(),lane="play-unsigned",canary=True)
        self.assertEqual(f.tag,"play-unsigned-canary-"+"a"*40+"-12-1")
        self.assertTrue(r["canary"])
    def test_unsigned_reject_signed_receipt_and_extras(self):
        for raw in [self.capsule({"signing_lane":"PLAY_UPLOAD"}),
                    self.capsule({"upload_cert_sha256":"b"*64}),
                    self.capsule(extra="extra.apk")]:
            data=raw.getvalue();f=Fake()
            with self.assertRaises(CustodyError):
                Custody("fake",f).deliver("tabletop","a"*40,"12","1",raw,"tabletop-play-unsigned.zip",
                    len(data),hashlib.sha256(data).hexdigest(),lane="play-unsigned",workflow="Tabletop PLAY_UPLOAD")
            self.assertEqual(f.calls,[])
    def fetch(self,f,**kwargs):
        sink=io.BytesIO()
        args=dict(app="tabletop",sha="a"*40,run="12",attempt="1",release_id=1,asset_id=2,
                  expected_hash=hashlib.sha256(f.asset).hexdigest(),sink=sink,workflow="Tabletop PLAY_UPLOAD")
        args.update(kwargs)
        r=Custody("fake",f).fetch_unsigned(**args)
        return r,sink
    def test_fetch_pinned_direct_and_redirect(self):
        for mode in [None,"redirect"]:
            f=UnsignedFake(self.capsule(),mode)
            r,sink=self.fetch(f)
            self.assertEqual(sink.getvalue(),f.asset)
            self.assertEqual(r["release_id"],1)
            self.assertEqual(r["asset_id"],2)
            self.assertEqual(r["build_identity"]["source_sha"],"a"*40)
            self.assertTrue(all(c[0]=="GET" for c in f.calls))
            self.assertTrue(all(not c[3] for c in f.calls if c[1]=="release-assets.githubusercontent.com"))
    def test_fetch_fail_closed_identity_acl_integrity(self):
        for mode in ["public","id","anon","wrong_member","wrong_tag","not_draft","wrong_name","corrupt","evil_redirect","changed"]:
            f=UnsignedFake(self.capsule(),mode)
            with self.assertRaises(CustodyError):self.fetch(f)
            self.assertTrue(all(c[0]=="GET" for c in f.calls))
        for kw in [{"app":"rotate"},{"sha":"c"*40},{"run":"13"},{"attempt":"2"},
                   {"workflow":"other"},{"expected_hash":"0"*64},{"release_id":0},{"asset_id":0}]:
            f=UnsignedFake(self.capsule())
            with self.assertRaises(CustodyError):self.fetch(f,**kw)
            self.assertTrue(all(c[0]=="GET" for c in f.calls))
    def test_fetch_reject_existing_sink_and_bad_capsule(self):
        f=UnsignedFake(self.capsule({"signing_lane":"PLAY_UPLOAD"}))
        with self.assertRaises(CustodyError):self.fetch(f)
        f=UnsignedFake(self.capsule())
        with self.assertRaises(CustodyError):self.fetch(f,sink=io.BytesIO(b"existing"))
        self.assertEqual(f.calls,[])
