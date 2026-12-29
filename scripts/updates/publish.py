#!/usr/bin/env python3
"""Recebe exclusivamente o bundle tar via stdin. Executado por comando SSH restrito."""
import base64, datetime, hashlib, json, os, re, shutil, subprocess, sys, tarfile, tempfile, zipfile
from bevans_retention import (CHANNELS, Policy, MARGIN, lock, safe_root, safe_stat, number,
    capacity_config, prune, prune_locked, totals, audit, INCOMING, release_dir, require, fsync_dir)
from pathlib import Path

ROOT=Path("/var/lib/bevans/updates")
CONFIG=Path("/etc/bevans/update-publish.json")
CERT="94acc46be73096c265c93ad15a1f3fafc673cfc3e8d7647ab7cd19f0a7abcaa8"
APKSIGNER="/usr/bin/apksigner"
LIMITS={"update-manifest.json":65536,"update-manifest.json.sig":8192,
        "bevans-arm64.apk":2147483647,"bevans-universal.apk":2147483647,
        "checksums.sha256":4096,"release-notes.md":65536}

def atomic_text(path,value):
    fd,tmp=tempfile.mkstemp(prefix=".pointer-",dir=path.parent)
    try:
        with os.fdopen(fd,"w") as f:
            os.fchmod(f.fileno(),0o640); os.fchown(f.fileno(),-1,path.parent.stat().st_gid)
            f.write(str(value)+"\n"); f.flush(); os.fsync(f.fileno())
        os.replace(tmp,path); fsync_dir(path.parent)
    finally:
        if os.path.exists(tmp): os.unlink(tmp)

def digest(path):
    with path.open("rb") as f: return hashlib.file_digest(f,"sha256").hexdigest() if hasattr(hashlib,"file_digest") else hash_stream(f)

def hash_stream(f):
    h=hashlib.sha256()
    for block in iter(lambda:f.read(1024*1024),b""): h.update(block)
    return h.hexdigest()

def require_apksigner():
    executable=Path(APKSIGNER)
    resolved=executable.resolve(strict=True)
    for item in (executable,resolved):
        info=item.stat()
        require(info.st_uid==0 and not info.st_mode & 0o022 and item.is_file(),"verificador inseguro")
    return executable

def verify_apk_signature(path):
    """Fail closed if Android signature or sole signing certificate is invalid."""
    executable=require_apksigner()
    result=subprocess.run([str(executable),"verify","--print-certs","--min-sdk-version","28",str(path)],
        stdin=subprocess.DEVNULL,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,
        env={"PATH":"/usr/bin:/bin","LC_ALL":"C","JAVA_TOOL_OPTIONS":"-Xmx128m"},
        timeout=120,check=True)
    require(len(result.stdout)<=16384,"saida invalida")
    lines=result.stdout.decode("ascii").splitlines()
    signers=[line for line in lines if re.fullmatch(r"Signer #[0-9]+ certificate SHA-256 digest: [0-9a-fA-F]{64}",line)]
    require(len(signers)==1 and signers[0].startswith("Signer #1 certificate SHA-256 digest: ")
            and signers[0].rsplit(" ",1)[1].lower()==CERT,"certificado Android invalido")

def verify_oracle_identity(path,manifest,public_key_sha,abis):
    """Direct VM builds are explicitly labelled; never masquerade as a CI run."""
    with zipfile.ZipFile(path) as apk:
        name="assets/bevans-release.json"
        require(apk.namelist().count(name)==1 and apk.getinfo(name).file_size<=8192,"identidade local ausente")
        identity=json.loads(apk.read(name))
        expected={"buildOrigin":"oracle-vm","channel":manifest["channel"],"commitSha":manifest["commitSha"],
                  "runtimeId":manifest["runtimeId"],"publicKeySha256":public_key_sha}
        require(identity==expected,"identidade local divergente")
        libs={}
        for item in apk.namelist():
            pieces=item.split("/")
            if len(pieces)==3 and pieces[0]=="lib" and pieces[2].endswith(".so"):
                libs.setdefault(pieces[1],set()).add(pieces[2])
        require(set(libs)==set(abis) and all(any("mapbox" in n.lower() for n in names) for names in libs.values()),"bibliotecas locais invalidas")
        return libs["arm64-v8a"]

def verify(folder,root):
    release_dir(folder)
    for name,limit in LIMITS.items():
        require(safe_stat(folder/name).st_size<=limit,"arquivo excede limite")
    safe_stat(root/"manifest-public.pem")
    raw=(folder/"update-manifest.json").read_bytes()
    signature=base64.b64decode((folder/"update-manifest.json.sig").read_text().strip(),validate=True)
    with tempfile.NamedTemporaryFile() as sig:
        sig.write(signature);sig.flush()
        subprocess.run(["openssl","dgst","-sha256","-verify",str(root/"manifest-public.pem"),
                        "-signature",sig.name,str(folder/"update-manifest.json")],check=True,stdout=subprocess.DEVNULL)
    m=json.loads(raw);c=m["channel"];v=m["versionCode"]
    require(m["schema"]==2 and c in CHANNELS and type(v) is int and 0<v<=2147483647
        and m["packageName"]=="com.bevans.app" and m["certificateSha256"]==CERT,"identidade invalida")
    require(isinstance(m["versionName"],str) and re.fullmatch(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)",m["versionName"]),"versao invalida")
    require(isinstance(m["commitSha"],str) and re.fullmatch(r"[a-f0-9]{40}",m["commitSha"])
        and isinstance(m["runtimeId"],str) and re.fullmatch(r"[a-f0-9]{64}",m["runtimeId"]),"origem invalida")
    released=datetime.datetime.fromisoformat(m["releasedAt"].replace("Z","+00:00"))
    require(released.tzinfo is not None,"data invalida")
    require(type(m["minAndroidSdk"]) is int and m["minAndroidSdk"]>=28
        and type(m["minInstalledVersionCode"]) is int and 1<=m["minInstalledVersionCode"]<=v,"compatibilidade invalida")
    require(isinstance(m["notes"],str) and len(m["notes"].encode("utf-16-le"))//2<=12000
        and (folder/"release-notes.md").read_bytes()==m["notes"].encode("utf-8"),"notas divergentes")
    require(len(m["artifacts"])==2 and {a["variant"] for a in m["artifacts"]}=={"arm64","universal"},"variantes invalidas")
    local="buildOrigin" in m
    if local:
        require(m["buildOrigin"]=="oracle-vm" and "provenance" not in m,"origem local invalida")
        der=subprocess.check_output(["openssl","pkey","-pubin","-in",str(root/"manifest-public.pem"),"-outform","DER"])
        key_sha=hashlib.sha256(der).hexdigest()
    arm_libraries=[]
    checks={}
    for a in m["artifacts"]:
        variant=a["variant"];name="bevans-"+variant+".apk";p=folder/name
        require(p.is_file() and not p.is_symlink(),"arquivo invalido")
        require(a["url"]==f"/atualizacoes/distribuicao/{c}/{v}/{variant}/apk","rota invalida")
        abis=["arm64-v8a"] if variant=="arm64" else ["arm64-v8a","armeabi-v7a","x86","x86_64"]
        require(sorted(a["abis"])==sorted(abis),"ABI invalida")
        require(type(a["bytes"]) is int and 0<a["bytes"]==p.stat().st_size<=LIMITS[name],"tamanho invalido")
        sha=digest(p);require(sha==a["sha256"],"checksum invalido");checks[name]=sha
        verify_apk_signature(p)
        if local: arm_libraries.append(verify_oracle_identity(p,m,key_sha,abis))
    if local: require(arm_libraries[0]==arm_libraries[1],"cobertura ARM64 divergente")
    require((folder/"release-notes.md").is_file(),"notas ausentes")
    lines=(folder/"checksums.sha256").read_text().splitlines()
    require(len(lines)==2 and set(lines)=={f"{sha}  {name}" for name,sha in checks.items()},"checksums invalidos")
    return c,v

def publish(stream,root,quota,reserve,baseline,policy=Policy()):
    with lock(root,".publish.lock"):
        return publish_locked(stream,root,quota,reserve,baseline,policy)

def publish_locked(stream,root,quota,reserve,baseline,policy):
    safe_root(root);capacity_config(quota,reserve)
    require(type(baseline) is int and baseline>=0,"baseline invalida")
    used,_=totals(root)
    staging=sum(totals(x)[0] for x in root.iterdir() if INCOMING.fullmatch(x.name))
    require(used-staging<=quota and staging<=quota,"cota inicial excedida; executar retencao independente")
    # Staging é temporário, limitado à própria cota e à reserva física.
    # Nenhum release é removido antes da validação completa do candidato.
    budget=min(quota-staging-MARGIN,shutil.disk_usage(root).free-reserve-MARGIN)
    require(budget>0,"sem espaco autorizado")
    with tempfile.TemporaryDirectory(prefix=".incoming-",dir=root) as temp:
        folder=Path(temp);seen=set();total=0
        with tarfile.open(fileobj=stream,mode="r|") as tar:
            for member in tar:
                name=member.name
                require(name in LIMITS and name not in seen and member.isfile() and not member.issparse(),"entrada recusada")
                require(0<member.size<=LIMITS[name] or name=="release-notes.md" and member.size==0,"tamanho recusado")
                total+=member.size;require(total<=budget and shutil.disk_usage(root).free>=reserve+member.size+MARGIN,"limite de armazenamento")
                with tar.extractfile(member) as src,(folder/name).open("xb") as out:
                    if member.size:
                        # Linux: reservar os blocos antes de aceitar o corpo. Se o FS
                        # não suporta prealocação, falhar fechado, sem ativar release.
                        os.posix_fallocate(out.fileno(),0,member.size)
                    require(shutil.disk_usage(root).free>=reserve+MARGIN,"reserva fisica insuficiente")
                    remaining=member.size
                    while remaining:
                        block=src.read(min(1024*1024,remaining))
                        require(block and shutil.disk_usage(root).free>=reserve+MARGIN,"reserva fisica insuficiente")
                        out.write(block);remaining-=len(block)
                    out.flush();os.fsync(out.fileno())
                    require(shutil.disk_usage(root).free>=reserve+MARGIN,"reserva fisica insuficiente")
                require((folder/name).stat().st_size==member.size,"transferencia incompleta")
                seen.add(name)
        require(seen==set(LIMITS),"bundle incompleto")
        c,v=verify(folder,root)
        # A trava POSIX é compartilhada pelo Java; nenhuma abertura ou Range em
        # andamento pode concorrer com a remoção ou mudança de ponteiros.
        with lock(root,"read.lock",reader=True):
            for channel in CHANNELS: safe_stat(root/channel,True)
            versions=[int(p.name) for channel in CHANNELS for p in (root/channel).iterdir() if p.is_dir() and p.name.isdecimal()]
            require(v>max([baseline,number(root/"highwater",0)]+versions),"versionCode nao monotono")
            dest=root/c/str(v);require(not dest.exists(),"versao ja existe")
            current=number(root/c/"current");gid=root.stat().st_gid
            prune_locked(root,quota,reserve,policy,active=folder,margin=MARGIN)
            for p in folder.iterdir():os.chown(p,-1,gid);p.chmod(0o640)
            os.chown(folder,-1,gid);folder.chmod(0o750);fsync_dir(folder)
            os.rename(folder,dest);fsync_dir(dest.parent)
            atomic_text(root/"highwater",v)
            if current is not None:atomic_text(root/c/"previous",current)
            atomic_text(root/c/"current",v)
            used,_=totals(root)
            if used>quota or shutil.disk_usage(root).free<reserve:
                audit("retention_post_publish_capacity_violation",channel=c,version=v)
                raise ValueError("espaco alterado apos ativacao; verificar ponteiros")
            audit("publication_activated",channel=c,version=v,used_bytes=used)
            return c,v

def rollback(root,channel):
    with lock(root,".publish.lock"),lock(root,"read.lock",reader=True):
        return rollback_locked(root,channel)

def rollback_locked(root,channel):
    require(channel in CHANNELS,"canal invalido")
    p=root/channel;current=number(p/"current");previous=number(p/"previous")
    require(current is not None and previous is not None and previous!=current,"sem versao anterior")
    require(verify(p/str(previous),root)==(channel,previous),"release anterior invalida")
    atomic_text(p/"previous",current);atomic_text(p/"current",previous)
    return channel,previous

def recover(root,channel,current,previous,minimum):
    """Reconciliação explícita pelo administrador; nunca escolhe release automaticamente."""
    require(channel in CHANNELS and type(current) is int and 0<current<=2147483647
            and (previous is None or type(previous) is int and 0<previous<=2147483647 and previous!=current)
            and type(minimum) is int and 0<=minimum<=2147483647,"recuperacao invalida")
    with lock(root,".publish.lock"),lock(root,"read.lock",reader=True):
        versions=[]
        for c in CHANNELS:
            folder=root/c;safe_stat(folder,True)
            for entry in folder.iterdir():
                if entry.name.isdecimal():
                    require(re.fullmatch(r"[1-9][0-9]{0,9}",entry.name) and int(entry.name)<=2147483647,"versao invalida")
                    release_dir(entry);versions.append(int(entry.name))
        folder=root/channel
        require(verify(folder/str(current),root)==(channel,current),"current invalido")
        if previous is not None:
            require(verify(folder/str(previous),root)==(channel,previous),"previous invalido")
        high=max([minimum,number(root/"highwater",0),current]+versions)
        atomic_text(root/"highwater",high)
        if previous is not None:atomic_text(folder/"previous",previous)
        else:
            old=folder/"previous"
            if old.exists() or old.is_symlink():
                safe_stat(old);old.unlink();fsync_dir(folder)
        atomic_text(folder/"current",current)
        audit("recovery_reconciled",channel=channel,version=current,highwater=high)
        return channel,current

def main():
    require(os.geteuid()==0,"requer executor restrito root")
    require(not ROOT.is_symlink() and ROOT.resolve()==ROOT,"root invalido")
    if len(sys.argv)==3 and sys.argv[1]=="--verify-bundle":
        safe_root(ROOT)
        folder=Path(sys.argv[2])
        require(folder.is_absolute() and folder.resolve()==folder,"diretorio invalido")
        print("OK",*verify(folder,ROOT))
        return
    cfg=json.loads(CONFIG.read_text())
    quota,reserve=cfg["quotaBytes"],cfg["reserveBytes"]
    policy=Policy.config(cfg.get("retention",{}))
    if len(sys.argv)==6 and sys.argv[1]=="--recover":
        require(cfg.get("enabled") is False and cfg.get("retentionEnabled") is False,"desabilitar publicacao e retencao antes da recuperacao")
        require(type(cfg.get("baselineVersionCode")) is int,"baseline invalida")
        result=recover(ROOT,sys.argv[2],int(sys.argv[3]),None if sys.argv[4]=="none" else int(sys.argv[4]),
                       max(cfg["baselineVersionCode"],int(sys.argv[5])))
    elif len(sys.argv)==3 and sys.argv[1]=="--rollback":
        result=rollback(ROOT,sys.argv[2])
    elif sys.argv[1:] in (["--prune"],["--dry-run"]):
        dry=sys.argv[1]=="--dry-run"
        require(dry or cfg.get("retentionEnabled") is True,"retencao desabilitada")
        require(prune(ROOT,quota,reserve,policy,dry_run=dry),"cota ou reserva insuficiente")
        result=("retention", "dry-run" if dry else "pruned")
    else:
        require(len(sys.argv)==1,"argumentos recusados")
        require(cfg.get("enabled") is True,"publicacao desabilitada")
        result=publish(sys.stdin.buffer,ROOT,quota,reserve,cfg["baselineVersionCode"],policy)
    print("OK",*result)
if __name__=="__main__":
    try: main()
    except Exception: print("Publicacao recusada; consulte o administrador.",file=sys.stderr);sys.exit(1)
