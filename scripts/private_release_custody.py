"""Private QA custody only. No signing, source build, public publication or deletion."""
import argparse, hashlib, http.client, io, json, os, re, secrets, sys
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
HEX64 = re.compile(r"[0-9a-f]{64}")
HEX40 = re.compile(r"[0-9a-f]{40}")
MAX = 2 * 1024**3 - 1
class CustodyError(Exception): pass
def require(ok, label):
    if not ok: raise CustodyError(label)
def digest(stream):
    h = hashlib.sha256(); size = 0
    while True:
        b = stream.read(1024 * 1024)
        if not b: return size, h.hexdigest()
        size += len(b)
        require(size <= MAX, "Maximum supported asset size exceeded")
        h.update(b)

def transport(method, host, path, token=None, body=None, ctype=None, size=None, binary=False):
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
            return status, location, digest(resp)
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
    def req(self, method, path, *, auth=True, host=API, body=None, ctype=None, size=None, binary=False):
        status, location, data = self.send(method, host, path, self.token if auth else None, body, ctype, size, binary)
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
    def download(self, path):
        s, loc, value=self.req("GET",path,binary=True)
        if s==200: return value
        require(s in {302,307} and isinstance(loc,str),"Asset readback failed")
        p=urlsplit(loc)
        require(p.scheme=="https" and p.hostname in CDN and p.netloc==p.hostname and not p.fragment,"Untrusted asset redirect")
        s,_,v=self.req("GET",p.path+("?" + p.query if p.query else ""),auth=False,host=p.hostname,binary=True)
        require(s==200,"Asset CDN readback failed")
        return v
    def deliver(self, app, sha, run, attempt, file, name, size, hexdigest, *, canary=False):
        require(app in APPS or (canary and app=="canary"),"Unapproved app")
        require(HEX40.fullmatch(sha) is not None and re.fullmatch(r"[1-9][0-9]*",run) is not None
                and re.fullmatch(r"[1-9][0-9]*",attempt) is not None,"Invalid provenance identity")
        require(HEX64.fullmatch(hexdigest) is not None and 0<size<=MAX,"Invalid artifact metadata")
        require(name==("synthetic-canary.txt" if canary else app+"-qa.zip"),"Unexpected asset name")
        file.seek(0)
        require(digest(file)==(size,hexdigest),"Local asset hash/size mismatch")
        file.seek(0)
        tag=f"qa-{app}-{sha}-{run}-{attempt}"
        self.private()
        self.api(ROOT+"/branches/main")
        self.available(tag)
        self.private()
        raw=json.dumps({"tag_name":tag,"target_commitish":"main","name":tag,"draft":True,"prerelease":True,
            "body":"Private custody only. Source SHA: "+sha+"\nRun: "+run+"/"+attempt+"\nSHA-256: "+hexdigest}).encode()
        s,_,r=self.req("POST",ROOT+"/releases",body=raw,ctype="application/json",size=len(raw))
        require(s==201 and isinstance(r,dict) and r.get("draft") is True and r.get("tag_name")==tag,"Draft creation not confirmed; no retry")
        rid=r.get("id")
        require(type(rid) is int and rid>0,"Invalid release ID")
        self.private()
        path=ROOT+"/releases/"+str(rid)
        require(self.req("GET",path,auth=False)[0]==404,"Anonymous release access not denied")
        require(self.api(path).get("draft") is True,"Release is no longer draft")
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
        require(self.download(asset)==(size,hexdigest),"Remote asset readback size/hash mismatch")
        self.private()
        final=self.api(path)
        require(final.get("draft") is True and final.get("tag_name")==tag,"Release changed during transfer")
        require(self.req("GET",path,auth=False)[0]==404 and self.req("GET",asset,auth=False,binary=True)[0]==404,
                "Anonymous access check failed after readback")
        # No publish, PATCH, DELETE, overwrite or retry. Owner with write ACL can use draft release.
        link=final.get("html_url")
        prefix="https://github.com/"+REPO+"/releases/"
        require(isinstance(link,str) and link.startswith(prefix) and "?" not in link and "#" not in link,"Unexpected release link")
        return {"release_id":rid,"asset_id":aid,"sha256":hexdigest,"bytes":size,"source_sha":sha,"private_draft":True,"url":link}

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

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--app",choices=sorted(APPS))
    parser.add_argument("--source-sha",required=True)
    parser.add_argument("--zip",type=Path)
    parser.add_argument("--sha256")
    parser.add_argument("--canary",action="store_true")
    args=parser.parse_args()
    client=Custody(os.environ.pop(TOKEN_ENV,""))
    run=os.environ.get("GITHUB_RUN_ID",""); attempt=os.environ.get("GITHUB_RUN_ATTEMPT","")
    if args.canary:
        require(not args.app and not args.zip and not args.sha256,"Canary cannot carry real files")
        f=io.BytesIO(b"App Factory synthetic private custody canary:"+secrets.token_hex(32).encode()+b"\n")
        size,sha=digest(f)
        result=client.deliver("canary",args.source_sha,run,attempt,f,"synthetic-canary.txt",size,sha,canary=True)
    else:
        require(args.app and args.zip and args.sha256,"Missing verified ZIP metadata")
        require(args.zip.is_file(),"ZIP not found")
        # Caller must produce already verified signed artifact and complete evidence.
        with args.zip.open("rb") as f:
            size,sha=digest(f)
            require(sha==args.sha256,"ZIP SHA-256 mismatch")
            f.seek(0)
            verify_bundle_zip(f, args.source_sha)
            result=client.deliver(args.app,args.source_sha,run,attempt,f,args.app+"-qa.zip",size,sha)
    print(json.dumps(result,sort_keys=True))
if __name__=="__main__":
    try: main()
    except CustodyError as e:
        print("Private custody blocked: "+str(e),file=sys.stderr); sys.exit(1)
    except Exception:
        print("Private custody incomplete; no automatic retry or credential output.",file=sys.stderr); sys.exit(1)
