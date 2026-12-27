"""Private QA and Tabletop PLAY_UPLOAD custody. No signing, build, store upload, public publication or deletion."""
import argparse, hashlib, http.client, io, json, os, re, secrets, sys, tempfile
from urllib.parse import quote, urlsplit, urlencode
from pathlib import Path
from zipfile import ZipFile

REPO = "riccardopinato/App-Factory-QA-Private"
ROOT = "/repos/" + REPO
REPO_ID = 1508650565
API = "api.github.com"
UPLOAD = "uploads.github.com"
CDN = {"release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com"}
TOKEN_ENV = "FACTORY_PRIVATE_DELIVERY_TOKEN"
APPS = {"rotate", "tabletop", "framelab"}
PLAY_APP = "tabletop"
PLAY_AAB = "Tabletop-Motion-Alarm-play-upload.aab"
UNSIGNED_AAB = "Tabletop-Motion-Alarm-play-unsigned.aab"
LANES = {"qa", "play-upload", "play-unsigned", "internal-unsigned"}
PLAY_PACKAGE = "com.riccardopinato.tabletopalarm"
PLAY_FIELDS = {"source_sha", "signing_lane", "upload_cert_sha256", "store_uploaded",
               "version_code", "application_id", "workflow", "run_id", "run_attempt"}
HEX64 = re.compile(r"[0-9a-f]{64}")
HEX40 = re.compile(r"[0-9a-f]{40}")
MAX = 2 * 1024**3 - 1
class CustodyError(Exception): pass
def require(ok, label):
    if not ok: raise CustodyError(label)
def digest(stream, sink=None):
    h = hashlib.sha256(); size = 0
    while True:
        b = stream.read(1024 * 1024)
        if not b: return size, h.hexdigest()
        size += len(b)
        require(size <= MAX, "Maximum supported asset size exceeded")
        h.update(b)
        if sink is not None:
            sink.write(b)

def transport(method, host, path, token=None, body=None, ctype=None, size=None, binary=False, sink=None):
    require(host in {API, UPLOAD} | CDN, "Unexpected host")
    require(path.startswith("/") and not path.startswith("//"), "Invalid endpoint")
    require(not token or host in {API, UPLOAD}, "Credential must not reach CDN")
    hdr = {"User-Agent":"App-Factory-private-custody", "Accept":"application/octet-stream" if binary else "application/vnd.github+json",
           "X-GitHub-Api-Version":"2022-11-28"}
    if token: hdr["Authorization"] = "Bearer " + token
    if body is not None:
        hdr["Content-Type"] = ctype
        hdr["Content-Length"] = str(size)
    conn = http.client.HTTPSConnection(host, timeout=60)
    try:
        conn.request(method, path, body=body, headers=hdr)
        resp = conn.getresponse(); status = resp.status
        location = resp.getheader("Location")
        if binary and status == 200:
            return status, location, digest(resp, sink)
        if status in {301,302,303,307,308}:
            return status, location, None
        data = resp.read(1048577)
        require(len(data) <= 1048576, "Unexpected response size")
        if status in {200,201} and data:
            try: data = json.loads(data)
            except ValueError: raise CustodyError("Unexpected response format") from None
        return status, location, data
    finally: conn.close()

class Custody:
    def __init__(self, token, send=transport):
        require(bool(token), "Private delivery credential unavailable")
        self.token, self.send = token, send
    def req(self, method, path, *, auth=True, host=API, body=None, ctype=None, size=None, binary=False, sink=None):
        args = (method, host, path, self.token if auth else None, body, ctype, size, binary)
        status, location, data = self.send(*args) if sink is None else self.send(*args, sink=sink)
        return status, location, data
    def api(self, path, expected=200):
        status, _, data = self.req("GET",path)
        require(status == expected, "Authenticated metadata request failed")
        return data
    def private(self):
        r = self.api(ROOT)
        require(isinstance(r,dict) and r.get("id")==REPO_ID and r.get("full_name")==REPO and r.get("private") is True
                and r.get("visibility")=="private" and r.get("default_branch")=="main" and r.get("has_pages") is False,
                "Repository identity/privacy mismatch")
        require(self.req("GET",ROOT,auth=False)[0]==404,"Anonymous repository access not denied")
    def available(self, tag):
        # Draft releases may not be returned by releases/tags; enumerate them too.
        require(self.req("GET",ROOT+"/git/ref/tags/"+quote(tag,safe=""))[0]==404,"Tag already exists or could not be checked")
        require(self.req("GET",ROOT+"/releases/tags/"+quote(tag,safe=""))[0]==404,"Release already exists or could not be checked")
        for page in range(1,101):
            rows=self.api(ROOT+"/releases?per_page=100&page="+str(page))
            require(isinstance(rows,list),"Invalid release listing")
            require(all(isinstance(x,dict) and x.get("tag_name")!=tag for x in rows),"Release tag collision")
            if len(rows)<100: return
        raise CustodyError("Release enumeration limit; no write performed")
    def download(self, path, sink=None):
        s, loc, value=self.req("GET",path,binary=True,sink=sink)
        if s==200: return value
        require(s in {302,307} and isinstance(loc,str),"Asset readback failed")
        p=urlsplit(loc)
        require(p.scheme=="https" and p.hostname in CDN and p.netloc==p.hostname and not p.fragment,"Untrusted asset redirect")
        s,_,v=self.req("GET",p.path+("?" + p.query if p.query else ""),auth=False,host=p.hostname,binary=True,sink=sink)
        require(s==200,"Asset CDN readback failed")
        return v
    def deliver(self, app, sha, run, attempt, file, name, size, hexdigest, *, canary=False, lane="qa", workflow=None):
        require(lane in LANES, "Unapproved custody lane")
        require(app == "canary" if canary else app in APPS and (lane == "qa" or app == PLAY_APP), "Unapproved app/lane")
        require(HEX40.fullmatch(sha) is not None and re.fullmatch(r"[1-9][0-9]*",run) is not None
                and re.fullmatch(r"[1-9][0-9]*",attempt) is not None,"Invalid provenance identity")
        require(HEX64.fullmatch(hexdigest) is not None and 0<size<=MAX,"Invalid artifact metadata")
        expected_name = ("synthetic-canary.txt" if lane == "qa" else "synthetic-"+lane+"-canary.txt") if canary else app+"-"+lane+".zip"
        require(name==expected_name,"Unexpected asset name")
        file.seek(0)
        require(digest(file)==(size,hexdigest),"Local asset hash/size mismatch")
        file.seek(0)
        identity = None
        if lane in {"play-upload", "play-unsigned", "internal-unsigned"}:
            if canary:
                require(re.fullmatch(rb"App Factory synthetic private custody canary:[0-9a-f]{64}\n", file.read(160)) is not None
                        and not file.read(1), "Commercial canary must be synthetic")
            else:
                # Validate the strict capsule even for a direct helper caller.
                identity = verify_internal_unsigned_zip(file, sha, run, attempt, workflow) if lane == "internal-unsigned" else verify_commercial_zip(file, sha, run, attempt, workflow, lane=lane)
            file.seek(0)
        tag=f"{lane}-{app}-{sha}-{run}-{attempt}"
        self.private()
        self.api(ROOT+"/branches/main")
        self.available(tag)
        self.private()
        raw=json.dumps({"tag_name":tag,"target_commitish":"main","name":tag,"draft":True,"prerelease":True,
            "body":"Private custody only. Source SHA: "+sha+"\nRun: "+run+"/"+attempt+"\nSHA-256: "+hexdigest + ("\nLane: "+lane+"; Store upload: false" if lane != "qa" else "")}).encode()
        s,_,r=self.req("POST",ROOT+"/releases",body=raw,ctype="application/json",size=len(raw))
        require(s==201 and isinstance(r,dict) and r.get("draft") is True and r.get("tag_name")==tag,"Draft creation not confirmed; no retry")
        rid=r.get("id")
        require(type(rid) is int and rid>0,"Invalid release ID")
        self.private()
        path=ROOT+"/releases/"+str(rid)
        require(self.req("GET",path,auth=False)[0]==404,"Anonymous release access not denied")
        release_before = self.api(path)
        require(release_before.get("draft") is True,"Release is no longer draft")
        if lane == "internal-unsigned":
            require(release_before.get("id")==rid and release_before.get("tag_name")==tag and release_before.get("assets")==[],
                    "Internal unsigned draft not uniquely identified or not empty")
        s,_,a=self.req("POST",path+"/assets?"+urlencode({"name":name}),host=UPLOAD,body=file,
                       ctype="application/octet-stream",size=size)
        require(s==201 and isinstance(a,dict) and a.get("name")==name and a.get("size")==size and a.get("state")=="uploaded",
                "Upload not confirmed; preserve private partial release, no retry")
        aid=a.get("id")
        require(type(aid) is int and aid>0,"Invalid asset ID")
        self.private()
        asset=ROOT+"/releases/assets/"+str(aid)
        require(self.req("GET",asset,auth=False)[0]==404,"Anonymous asset metadata not denied")
        require(self.req("GET",asset,auth=False,binary=True)[0]==404,"Anonymous asset bytes not denied")
        if lane == "internal-unsigned":
            self.assert_internal_asset(path, asset, rid, aid, tag, name, size)
        require(self.download(asset)==(size,hexdigest),"Remote asset readback size/hash mismatch")
        self.private()
        final=self.api(path)
        require(final.get("draft") is True and final.get("tag_name")==tag,"Release changed during transfer")
        if lane == "internal-unsigned":
            self.assert_internal_asset(path, asset, rid, aid, tag, name, size)
        require(self.req("GET",path,auth=False)[0]==404 and self.req("GET",asset,auth=False,binary=True)[0]==404,
                "Anonymous access check failed after readback")
        # No publish, PATCH, DELETE, overwrite or retry. Owner with write ACL can use draft release.
        link=final.get("html_url")
        prefix="https://github.com/"+REPO+"/releases/"
        require(isinstance(link,str) and link.startswith(prefix) and "?" not in link and "#" not in link,"Unexpected release link")
        result = {"release_id":rid,"asset_id":aid,"sha256":hexdigest,"bytes":size,"source_sha":sha,"private_draft":True,"url":link}
        if lane != "qa":
            result.update({"lane": lane, "store_uploaded": False, "canary": canary})
            if identity is not None:
                result["build_identity"] = identity
        return result

    def assert_internal_asset(self, path, asset, rid, aid, tag, name, size):
        release = self.api(path)
        require(isinstance(release,dict) and release.get("id")==rid and release.get("draft") is True and
                release.get("tag_name")==tag, "Internal unsigned release identity mismatch")
        members=release.get("assets")
        require(isinstance(members,list) and len(members)==1 and isinstance(members[0],dict),
                "Internal unsigned asset not uniquely bound to release")
        row=self.api(asset)
        for item in (members[0],row):
            require(isinstance(item,dict) and item.get("id")==aid and item.get("name")==name and
                    item.get("state")=="uploaded" and type(item.get("size")) is int and item["size"]==size,
                    "Internal unsigned asset metadata mismatch")

    def fetch_unsigned(self, app, sha, run, attempt, release_id, asset_id, expected_hash, sink, workflow, *, lane="play-unsigned"):
        require(lane in {"play-unsigned","internal-unsigned"}, "Invalid unsigned lane")
        """Read only from the pinned private draft. Caller must supply a new local temporary file."""
        require(app == PLAY_APP and HEX40.fullmatch(sha) is not None and
                re.fullmatch(r"[1-9][0-9]*", run) is not None and
                re.fullmatch(r"[1-9][0-9]*", attempt) is not None and
                HEX64.fullmatch(expected_hash) is not None, "Invalid unsigned provenance")
        require(type(release_id) is int and release_id > 0 and
                type(asset_id) is int and asset_id > 0, "Invalid pinned custody IDs")
        require(sink.tell() == 0 and sink.read(1) == b"", "Unsigned output must be empty")
        tag = f"{lane}-{app}-{sha}-{run}-{attempt}"
        path = ROOT+"/releases/"+str(release_id)
        asset = ROOT+"/releases/assets/"+str(asset_id)
        expected_name = app+"-"+lane+".zip"
        def metadata():
            self.private()
            require(self.req("GET",path,auth=False)[0]==404 and
                    self.req("GET",asset,auth=False)[0]==404 and
                    self.req("GET",asset,auth=False,binary=True)[0]==404,
                    "Anonymous unsigned custody not denied")
            release = self.api(path)
            require(isinstance(release,dict) and release.get("id")==release_id and
                    release.get("draft") is True and release.get("tag_name")==tag,
                    "Unsigned release identity mismatch")
            assets = release.get("assets")
            require(isinstance(assets,list) and len(assets)==1 and isinstance(assets[0],dict) and
                    assets[0].get("id")==asset_id, "Unsigned asset not uniquely bound to release")
            row = self.api(asset)
            require(isinstance(row,dict) and row.get("id")==asset_id and row.get("name")==expected_name and
                    row.get("state")=="uploaded" and type(row.get("size")) is int and
                    0<row["size"]<=MAX and assets[0].get("name")==expected_name and
                    assets[0].get("state")=="uploaded" and assets[0].get("size")==row["size"],
                    "Unsigned asset metadata mismatch")
            return row["size"]
        size=metadata()
        require(self.download(asset,sink=sink)==(size,expected_hash), "Remote unsigned hash/size mismatch")
        sink.flush()
        sink.seek(0)
        require(digest(sink)==(size,expected_hash), "Local unsigned hash/size mismatch")
        sink.seek(0)
        identity=verify_internal_unsigned_zip(sink,sha,run,attempt,workflow) if lane=="internal-unsigned" else verify_commercial_zip(sink,sha,run,attempt,workflow,lane="play-unsigned")
        require(metadata()==size,"Unsigned custody changed during fetch")
        sink.seek(0)
        return {"release_id":release_id,"asset_id":asset_id,"sha256":expected_hash,
                "bytes":size,"source_sha":sha,"private_draft":True,"lane":lane,
                "store_uploaded":False,"build_identity":identity}

def verify_bundle_zip(file, sha):
    # Only the two expected signed binaries and two explicit receipts may travel.
    with ZipFile(file) as z:
        names = z.namelist()
        require(len(names) == 4 and len(set(names)) == 4, "Expected exactly four ZIP entries")
        require(all(re.fullmatch(r"[A-Za-z0-9._-]+", n) and n not in {".", ".."} for n in names),
                "ZIP must contain unique flat safe file names")
        apk = [n for n in names if n.endswith(".apk")]
        aab = [n for n in names if n.endswith(".aab")]
        require(len(apk) == len(aab) == 1 and set(names) == {apk[0], aab[0], "SHA256SUMS.txt", "BUILD_IDENTITY.txt"},
                "Only APK, AAB and explicit receipts allowed")
        require(sum(i.file_size for i in z.infolist()) <= MAX and all(not i.is_dir() for i in z.infolist()), "ZIP entry limit exceeded")
        require(z.getinfo("SHA256SUMS.txt").file_size <= 4096 and z.getinfo("BUILD_IDENTITY.txt").file_size <= 16384, "Receipt too large")
        checks = {}
        for line in z.read("SHA256SUMS.txt").decode("utf-8").splitlines():
            m = re.fullmatch(r"([0-9a-f]{64})  ([A-Za-z0-9._-]+)", line)
            require(m is not None and m[2] not in checks, "Invalid binary checksum receipt")
            checks[m[2]] = m[1]
        require(set(checks) == {apk[0], aab[0]}, "Incomplete binary checksum receipt")
        for name in checks:
            with z.open(name) as binary:
                size, checksum = digest(binary)
                require(size > 0 and checksum == checks[name], "Inner binary checksum mismatch")
        receipt = z.read("BUILD_IDENTITY.txt").decode("utf-8").splitlines()
        require([line for line in receipt if line.startswith("source_sha=")] == [f"source_sha={sha}"],
                "Build identity source SHA mismatch")

def verify_play_upload_zip(file, sha, run, attempt, workflow):
    return verify_commercial_zip(file, sha, run, attempt, workflow, lane="play-upload")

def verify_commercial_zip(file, sha, run, attempt, workflow, *, lane):
    require(lane in {"play-upload", "play-unsigned"}, "Invalid commercial lane")
    signed = lane == "play-upload"
    binary_name = PLAY_AAB if signed else UNSIGNED_AAB
    fields = PLAY_FIELDS if signed else PLAY_FIELDS - {"upload_cert_sha256"}
    # This is metadata/readback verification, not certificate or signature
    # cryptographic verification. The gated caller verifies the signed AAB first.
    require(HEX40.fullmatch(sha) is not None, "Invalid source SHA")
    require(isinstance(workflow, str) and 0 < len(workflow) <= 128 and workflow.isprintable(),
            "Invalid workflow identity")
    expected = {binary_name, "SHA256SUMS.txt", "BUILD_IDENTITY.txt"}
    with ZipFile(file) as z:
        names = z.namelist()
        require(len(names) == len(expected) and set(names) == expected,
                "Commercial lane requires exactly AAB and two receipts")
        require(sum(i.file_size for i in z.infolist()) <= MAX and all(not i.is_dir() for i in z.infolist()),
                "ZIP entry limit exceeded")
        require(z.getinfo("SHA256SUMS.txt").file_size <= 4096 and
                z.getinfo("BUILD_IDENTITY.txt").file_size <= 16384, "Receipt too large")
        checks = z.read("SHA256SUMS.txt").decode("utf-8").splitlines()
        require(len(checks) == 1, "Expected exactly one AAB checksum")
        match = re.fullmatch(r"([0-9a-f]{64})  "+re.escape(binary_name), checks[0])
        require(match is not None, "Invalid AAB checksum receipt")
        with z.open(binary_name) as binary:
            size, checksum = digest(binary)
            require(size > 0 and checksum == match[1], "Inner AAB checksum mismatch")
        receipt = {}
        for line in z.read("BUILD_IDENTITY.txt").decode("utf-8").splitlines():
            key, sep, value = line.partition("=")
            require(sep == "=" and key in fields and key not in receipt and
                    value and value.isprintable(), "Invalid PLAY_UPLOAD identity receipt")
            receipt[key] = value
        require(set(receipt) == fields, "Incomplete PLAY_UPLOAD identity")
        require(receipt["source_sha"] == sha and receipt["signing_lane"] == ("PLAY_UPLOAD" if signed else "PLAY_UNSIGNED") and
                (not signed or HEX64.fullmatch(receipt["upload_cert_sha256"]) is not None) and
                receipt["store_uploaded"] == "false" and receipt["application_id"] == PLAY_PACKAGE and
                receipt["workflow"] == workflow and receipt["run_id"] == run and
                receipt["run_attempt"] == attempt, "PLAY_UPLOAD identity mismatch")
        code = receipt["version_code"]
        require(re.fullmatch(r"[1-9][0-9]{0,9}", code) is not None and int(code) <= 2100000000,
                "Invalid PLAY_UPLOAD version code")
    return receipt

def verify_internal_unsigned_zip(file, sha, run, attempt, workflow):
    # Custody validates strict byte identity and metadata, not signatures. The
    # authorized workflow must build/verify unsigned binaries before transport.
    require(HEX40.fullmatch(sha) is not None, "Invalid source SHA")
    require(isinstance(workflow,str) and 0<len(workflow)<=128 and workflow.isprintable(),
            "Invalid workflow identity")
    fields=PLAY_FIELDS-{"upload_cert_sha256"}
    binaries={"unsigned.apk","unsigned.aab"}
    expected=binaries|{"SHA256SUMS.txt","BUILD_IDENTITY.txt"}
    with ZipFile(file) as z:
        names=z.namelist()
        require(len(names)==len(expected) and set(names)==expected,"Internal unsigned lane requires exactly APK, AAB and two receipts")
        require(sum(i.file_size for i in z.infolist())<=MAX and all(not i.is_dir() for i in z.infolist()),"ZIP entry limit exceeded")
        require(z.getinfo("SHA256SUMS.txt").file_size<=4096 and z.getinfo("BUILD_IDENTITY.txt").file_size<=16384,"Receipt too large")
        checks={}
        for line in z.read("SHA256SUMS.txt").decode("utf-8").splitlines():
            match=re.fullmatch(r"([0-9a-f]{64})  (unsigned\.(?:apk|aab))",line)
            require(match is not None and match[2] not in checks,"Invalid internal unsigned checksum receipt")
            checks[match[2]]=match[1]
        require(set(checks)==binaries,"Incomplete internal unsigned checksum receipt")
        for name,expected_hash in checks.items():
            with z.open(name) as binary:
                size,checksum=digest(binary)
                require(size>0 and checksum==expected_hash,"Inner binary checksum mismatch")
        receipt={}
        for line in z.read("BUILD_IDENTITY.txt").decode("utf-8").splitlines():
            key,sep,value=line.partition("=")
            require(sep=="=" and key in fields and key not in receipt and value and value.isprintable(),
                    "Invalid INTERNAL_UNSIGNED identity receipt")
            receipt[key]=value
        require(set(receipt)==fields,"Incomplete INTERNAL_UNSIGNED identity")
        require(receipt["source_sha"]==sha and receipt["signing_lane"]=="INTERNAL_UNSIGNED" and
                receipt["store_uploaded"]=="false" and receipt["application_id"]==PLAY_PACKAGE and
                receipt["workflow"]==workflow and receipt["run_id"]==run and receipt["run_attempt"]==attempt,
                "INTERNAL_UNSIGNED identity mismatch")
        code=receipt["version_code"]
        require(re.fullmatch(r"[1-9][0-9]{0,9}",code) is not None and int(code)<=2100000000,
                "Invalid INTERNAL_UNSIGNED version code")
    return receipt

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--app",choices=sorted(APPS))
    parser.add_argument("--lane",choices=sorted(LANES),default="qa")
    parser.add_argument("--source-sha",required=True)
    parser.add_argument("--zip",type=Path)
    parser.add_argument("--sha256")
    parser.add_argument("--canary",action="store_true")
    parser.add_argument("--release-id",type=int)
    parser.add_argument("--asset-id",type=int)
    parser.add_argument("--output","--download-to",dest="output",type=Path)
    args=parser.parse_args()
    require(args.canary or args.lane == "qa" or args.app == PLAY_APP, "Commercial lanes only support Tabletop")
    fetch = args.output is not None or args.release_id is not None or args.asset_id is not None
    if fetch:
        require(args.lane in {"play-unsigned","internal-unsigned"} and args.app == PLAY_APP and not args.canary and
                args.zip is None and args.output is not None and args.release_id is not None and
                args.asset_id is not None and args.sha256 is not None,"Invalid unsigned fetch arguments")
        require(not args.output.exists() and not args.output.is_symlink(),"Unsigned output already exists")
    client=Custody(os.environ.pop(TOKEN_ENV,""))
    run=os.environ.get("GITHUB_RUN_ID",""); attempt=os.environ.get("GITHUB_RUN_ATTEMPT","")
    if fetch:
        # Same-directory temporary file, create final path exclusively after verification.
        with tempfile.NamedTemporaryFile(mode="w+b",dir=args.output.parent,prefix=".unsigned-",delete=True) as f:
            result=client.fetch_unsigned(args.app,args.source_sha,run,attempt,args.release_id,args.asset_id,args.sha256,f,
                                         os.environ.get("GITHUB_WORKFLOW"),lane=args.lane)
            os.link(f.name,args.output)
    elif args.canary:
        require(not args.app and not args.zip and not args.sha256,"Canary cannot carry real files")
        f=io.BytesIO(b"App Factory synthetic private custody canary:"+secrets.token_hex(32).encode()+b"\n")
        size,sha=digest(f)
        name = "synthetic-canary.txt" if args.lane == "qa" else "synthetic-"+args.lane+"-canary.txt"
        result=client.deliver("canary",args.source_sha,run,attempt,f,name,size,sha,canary=True,lane=args.lane)
    else:
        require(args.app and args.zip and args.sha256,"Missing verified ZIP metadata")
        require(args.zip.is_file(),"ZIP not found")
        # Caller must produce already verified signed artifact and complete evidence.
        with args.zip.open("rb") as f:
            size,sha=digest(f)
            require(sha==args.sha256,"ZIP SHA-256 mismatch")
            f.seek(0)
            if args.lane == "qa":
                verify_bundle_zip(f, args.source_sha)
            result=client.deliver(args.app,args.source_sha,run,attempt,f,args.app+"-"+args.lane+".zip",size,sha,
                                  lane=args.lane,workflow=os.environ.get("GITHUB_WORKFLOW"))
    print(json.dumps(result,sort_keys=True))
if __name__=="__main__":
    try: main()
    except CustodyError as e:
        print("Private custody blocked: "+str(e),file=sys.stderr); sys.exit(1)
    except Exception:
        print("Private custody incomplete; no automatic retry or credential output.",file=sys.stderr); sys.exit(1)
