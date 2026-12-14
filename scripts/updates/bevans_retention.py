"""Retenção de releases imutáveis, sem seguir links e sob locks do publicador/leitor."""
import contextlib
import dataclasses
import fcntl
import json
import os
import re
import shutil
import stat
import sys
import time
import uuid
from pathlib import Path

CHANNELS=("stable","experimental")
FILES=frozenset(("update-manifest.json","update-manifest.json.sig","bevans-arm64.apk",
                 "bevans-universal.apk","checksums.sha256","release-notes.md"))
VERSION=re.compile(r"[1-9][0-9]{0,9}\Z")
INCOMING=re.compile(r"\.incoming-[a-z0-9_]{8}\Z")
POINTER=re.compile(r"\.pointer-[a-z0-9_]{8}\Z")
TRASH=re.compile(r"\.trash-[0-9a-f]{32}\Z")
MARGIN=65536

def require(ok,message):
    if not ok: raise ValueError(message)

def safe_stat(path, directory=False):
    s=path.lstat()
    require((stat.S_ISDIR(s.st_mode) if directory else stat.S_ISREG(s.st_mode))
            and s.st_uid==os.geteuid() and not s.st_mode & 0o022
            and (directory or s.st_nlink==1),"armazenamento inseguro")
    return s

def safe_root(root):
    require(root.is_absolute() and root.resolve()==root,"root invalido")
    safe_stat(root,True)

def regular_or_missing(path):
    try: return safe_stat(path)
    except FileNotFoundError: return None

def number(path, default=None):
    if regular_or_missing(path) is None: return default
    with path.open("rb") as f: raw=f.read(33)
    require(len(raw)<=32,"ponteiro invalido")
    val=raw.decode("ascii").strip()
    require(VERSION.fullmatch(val) and int(val)<=2147483647,"ponteiro invalido")
    return int(val)

def fsync_dir(path):
    fd=os.open(path,os.O_RDONLY|os.O_DIRECTORY|os.O_NOFOLLOW)
    try: os.fsync(fd)
    finally: os.close(fd)

@contextlib.contextmanager
def lock(root, name, reader=False):
    safe_root(root)
    flags=os.O_RDWR|os.O_CLOEXEC|os.O_NOFOLLOW
    if not reader: flags|=os.O_CREAT
    fd=os.open(root/name,flags,0o600)
    try:
        s=safe_stat(root/name)
        actual=os.fstat(fd)
        require((s.st_dev,s.st_ino)==(actual.st_dev,actual.st_ino),"lock substituido")
        try:
            if reader: fcntl.lockf(fd,fcntl.LOCK_EX|fcntl.LOCK_NB,0)
            else: fcntl.flock(fd,fcntl.LOCK_EX|fcntl.LOCK_NB)
        except BlockingIOError as e:
            raise ValueError("armazenamento em uso; nenhuma limpeza") from e
        yield
    finally:
        os.close(fd)

@dataclasses.dataclass(frozen=True)
class Policy:
    keep_previous:int=2
    max_age_days:int=30
    grace_hours:int=24
    temp_hours:int=24
    def __post_init__(self):
        for value,low,high in ((self.keep_previous,1,10),(self.max_age_days,1,3650),
                               (self.grace_hours,1,720),(self.temp_hours,1,720)):
            require(type(value) is int and low<=value<=high,"politica invalida")
    @classmethod
    def config(cls,cfg):
        require(isinstance(cfg,dict),"politica invalida")
        return cls(cfg.get("keepPrevious",2),cfg.get("maxAgeDays",30),
                   cfg.get("resumeGraceHours",24),cfg.get("temporaryAgeHours",24))

def capacity_config(quota,reserve):
    require(type(quota) is int and quota>0 and type(reserve) is int and reserve>=0,
            "limites invalidos")

def totals(path):
    """Bytes lógicos e blocos ocupados; links e arquivos especiais são recusados."""
    s=path.lstat()
    if stat.S_ISDIR(s.st_mode):
        safe_stat(path,True)
        logical=allocated=0
        for child in path.iterdir():
            a,b=totals(child);logical+=a;allocated+=b
        return logical,allocated
    s=safe_stat(path)
    return s.st_size,s.st_blocks*512

def release_dir(path,partial=False):
    safe_stat(path,True)
    names={x.name for x in path.iterdir()}
    require(names<=FILES if partial else names==FILES,"release ou temporario desconhecido")
    for name in names: safe_stat(path/name)

@dataclasses.dataclass(frozen=True)
class Candidate:
    path:Path
    reason:str
    logical:int
    allocated:int
    age:float

def candidate(path,reason,age):
    logical,allocated=totals(path)
    return Candidate(path,reason,logical,allocated,age)

def inventory(root,policy,now,active=None):
    ordinary=[]; optional=[]
    for channel in CHANNELS:
        folder=root/channel; safe_stat(folder,True)
        current=number(folder/"current")
        previous=number(folder/"previous")
        versions={}
        for path in folder.iterdir():
            name=path.name
            if name in ("current","previous"): continue
            if POINTER.fullmatch(name):
                s=safe_stat(path)
                age=now-s.st_mtime
                if age>=policy.temp_hours*3600: ordinary.append(candidate(path,"ponteiro_temporario",age))
                continue
            require(VERSION.fullmatch(name) and int(name)<=2147483647,"entrada de canal desconhecida")
            release_dir(path)
            versions[int(name)]=path
        require((current is None and not versions) or current in versions,"current ausente ou invalido")
        require(previous is None or previous in versions,"previous invalido")
        # Uma versão posterior ao current pode ser rollback ou publicação interrompida:
        # preservá-la para diagnóstico, nunca decidir automaticamente o seu destino.
        older=sorted((v for v in versions if v<current),reverse=True) if current is not None else []
        protected={current,previous}
        if older: protected.add(older[0])
        for index,v in enumerate(older):
            path=versions[v]
            age=now-safe_stat(path,True).st_mtime
            if v in protected or age<policy.grace_hours*3600: continue
            item=candidate(path,"retencao" if index>=policy.keep_previous or age>=policy.max_age_days*86400
                           else "pressao_cota",age)
            (ordinary if item.reason=="retencao" else optional).append(item)
    for path in root.iterdir():
        if path==active: continue
        if INCOMING.fullmatch(path.name) or TRASH.fullmatch(path.name):
            release_dir(path,partial=True)
            age=now-safe_stat(path,True).st_mtime
            if TRASH.fullmatch(path.name) or age>=policy.temp_hours*3600:
                ordinary.append(candidate(path,"limpeza_interrompida" if TRASH.fullmatch(path.name)
                                          else "upload_abandonado",age))
        elif POINTER.fullmatch(path.name):
            age=now-safe_stat(path).st_mtime
            if age>=policy.temp_hours*3600: ordinary.append(candidate(path,"ponteiro_temporario",age))
    # Ordem determinística: antigos primeiro, sem usar nomes externos.
    order=lambda x:(-x.age,str(x.path.relative_to(root)))
    return sorted(ordinary,key=order),sorted(optional,key=order)

def plan(root,quota,reserve,policy,active=None,margin=0,now=None):
    capacity_config(quota,reserve);safe_root(root)
    used,_=totals(root); free=shutil.disk_usage(root).free
    ordinary,optional=inventory(root,policy,time.time() if now is None else now,active)
    selected=list(ordinary)
    remaining=used-sum(x.logical for x in selected)
    projected=free+sum(x.allocated for x in selected)
    for item in optional:
        if remaining+margin<=quota and projected>=reserve+margin: break
        selected.append(item);remaining-=item.logical;projected+=item.allocated
    return selected,remaining,projected,remaining+margin<=quota and projected>=reserve+margin

def audit(event,**fields):
    print(json.dumps({"event":event,**fields},sort_keys=True),file=sys.stderr,flush=True)

def remove(root,item):
    path=item.path
    if path.is_dir():
        release_dir(path,partial=bool(INCOMING.fullmatch(path.name) or TRASH.fullmatch(path.name)))
        require(shutil.rmtree.avoids_symlink_attacks,"rmtree sem protecao")
        if TRASH.fullmatch(path.name): trash=path
        else:
            trash=root/(".trash-"+uuid.uuid4().hex)
            os.rename(path,trash)
            fsync_dir(path.parent);fsync_dir(root)
        shutil.rmtree(trash);fsync_dir(root)
    else:
        safe_stat(path)
        require(POINTER.fullmatch(path.name),"arquivo nao elegivel")
        path.unlink();fsync_dir(path.parent)

def prune_locked(root,quota,reserve,policy,*,dry_run=False,active=None,margin=0,now=None):
    """Chamador deve deter .publish.lock e read.lock exclusivos."""
    selected,remaining,free,ok=plan(root,quota,reserve,policy,active,margin,now)
    for item in selected:
        audit("retention_candidate",path=str(item.path.relative_to(root)),reason=item.reason,
              bytes=item.logical,dry_run=dry_run)
    audit("retention_plan",remaining_bytes=remaining,projected_free_bytes=free,
          capacity_ok=ok,dry_run=dry_run)
    if dry_run: return ok
    # Se nem todos os elegíveis bastam, não consumir rollback nem remover por tentativa.
    require(ok,"cota ou reserva insuficiente; releases protegidos")
    for item in selected:
        remove(root,item)
        audit("retention_removed",path=str(item.path.relative_to(root)),bytes=item.logical)
    used,_=totals(root)
    require(used+margin<=quota and shutil.disk_usage(root).free>=reserve+margin,
            "espaco insuficiente apos limpeza")
    return True

def prune(root,quota,reserve,policy,*,dry_run=False,now=None):
    with lock(root,".publish.lock"),lock(root,"read.lock",reader=True):
        return prune_locked(root,quota,reserve,policy,dry_run=dry_run,now=now)
