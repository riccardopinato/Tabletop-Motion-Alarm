import io, hashlib, json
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
            self.asset=b.read(); return 201,None,{"id":2,"name":"rotate-qa.zip","size":len(self.asset),"state":"uploaded"}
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
