"""Transport adapter for the EXISTING authenticated MCP dispatcher.

The caller must already have verified Auth0 and authorized the owner.
Never register the tools in an anonymous route. No bearer tokens or secrets
are passed to the local broker.
"""
import json
import socket

SOCKET = "/run/bevans-infra-admin.sock"
MAX_BYTES = 65536
SERVICES = {"type": "string", "enum": ["nginx", "postgresql", "mcp", "backend"]}
ID = {"type": "string", "pattern": "^[a-f0-9]{32}$"}

def schema(properties):
    return {"type":"object", "properties":properties, "required":list(properties),
            "additionalProperties":False}

DEFINITIONS = {
    "service_status": ("Estado systemd verificável", {"service": SERVICES}),
    "infra_logs": ("Eventos de journal classificados, sem mensagens sensíveis",
                   {"service": SERVICES, "limit":{"type":"integer","minimum":1,"maximum":50}}),
    "infra_config_status": ("Flags permitidas e identidade operacional do backend", {}),
    "infra_tls_status": ("Certificado HTTPS local com validação de hostname", {}),
    "infra_nginx_test": ("Valida configuração Nginx, sem reload", {}),
    "infra_plan_read": ("Lê somente plano de implantação autorizado", {}),
    "infra_plan_write": ("Atualiza plano em staging com compare-and-swap; não implanta",
        {"expected_sha256":{"type":["string","null"]},
         "value":{"type":"object","properties":{
             "frontendSha":{"type":"string","pattern":"^[a-f0-9]{40}$"},
             "backendSha":{"type":"string","pattern":"^[a-f0-9]{40}$"},
             "jarSha256":{"type":"string","pattern":"^[a-f0-9]{64}$"},
             "versionCode":{"type":"integer","minimum":1,"maximum":2147483647},
             "channel":{"type":"string","enum":["experimental","stable"]}},
             "required":["frontendSha","backendSha","jarSha256","versionCode","channel"],
             "additionalProperties":False}}),
    "infra_backup_create": ("Cria backup PostgreSQL local consistente em job rastreável", {}),
    "infra_backup_restore_check": ("Ensaia restauração isolada de backup existente",
                                   {"backup_id":ID}),
    "infra_migration_status": ("Consulta estado da migration 039, sem alterar banco", {}),
    "infra_migration_039": ("Aplica somente migration 039 com política local e backup restaurado",
                            {"backup_id":ID,"restore_job_id":ID}),
    "infra_job_status": ("Consulta resultado persistido de job", {"job_id":ID}),
}

SIGNED_TICKET = {"type":"object","properties":{
    "schemaVersion":{"type":"integer","const":1},
    "action":{"type":"string"},
    "parameters":{"type":"object"},
    "expiresAt":{"type":"integer"},
    "nonce":ID},
    "required":["schemaVersion","action","parameters","expiresAt","nonce"],
    "additionalProperties":False}
SIGNED_ARGS = {"ticket":SIGNED_TICKET,"signature":{"type":"string","maxLength":2048}}
for op,description in {
    "nginx_reload":"Recarrega Nginx somente com ticket assinado e hash da configuração",
    "tls_renew":"Renova certificado existente somente se devido e com ticket assinado",
    "publisher_disable":"Desabilita publicação/retention com ticket assinado; nunca habilita",
    "backend_restart":"Reinício controlado de unit Java verificada, com ticket assinado",
    "backend_deploy":"Implanta JAR privado previamente preparado, CI aprovado e ticket assinado",
    "backend_rollback":"Restaura JAR anterior sem rollback de schema, com ticket assinado",
    "mcp_update":"Atualiza server.py não privilegiado com assinatura externa e rollback automático",
}.items():
    props=dict(SIGNED_ARGS)
    if op=="mcp_update":
        props["source_base64"]={"type":"string","maxLength":48000}
    DEFINITIONS["infra_"+op]=(description,props)
DEFINITIONS.update({
    "infra_backend_deploy_status":("Confere identidade e hashes do backend gerenciado",{}),
    "infra_mcp_update_status":("Confere hashes da unit e código MCP não privilegiado",{}),
    "infra_mcp_update_confirm":("Confirma atualização MCP após chamada autenticada",
        {"job_id":ID,"candidate_sha256":{"type":"string","pattern":"^[a-f0-9]{64}$"}}),
})

def tool_definitions():
    result=[{"name":name,"description":desc,"inputSchema":schema(props)}
            for name,(desc,props) in DEFINITIONS.items()]
    for tool in result:
        if tool["name"]=="service_status":
            tool["inputSchema"]["required"]=[]
    return result

def invoke(name, arguments, *, owner_authorized=False):
    if owner_authorized is not True:
        return {"ok":False, "error":"owner_authorization_required"}
    if name not in DEFINITIONS or not isinstance(arguments, dict):
        return {"ok":False, "error":"operation_not_allowed"}
    raw = json.dumps({"operation":name,"arguments":arguments}, separators=(",",":")).encode()+b"\n"
    if len(raw) > MAX_BYTES:
        return {"ok":False,"error":"request_too_large"}
    try:
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as client:
            client.settimeout(20)
            client.connect(SOCKET)
            client.sendall(raw)
            with client.makefile("rb") as stream:
                response = stream.readline(MAX_BYTES+1)
            if len(response) > MAX_BYTES or not response.endswith(b"\n"):
                return {"ok":False,"error":"invalid_broker_response"}
            return json.loads(response)
    except (OSError, ValueError):
        return {"ok":False,"error":"broker_unavailable"}
