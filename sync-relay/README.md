# UltraTV — relay HTTPS de homologação
Serviço independente e sem catálogo de terceiros. Guarda exclusivamente envelopes AES-GCM, identificadores, hashes de tokens e revisões. Não recebe o código de 43 caracteres. A app usa GET/PUT/DELETE em /api/v1/vault/{id} (Bearer derivado e If-Match numérico em gravações).

## Executar laboratório
Na raiz do repositório: `bash scripts/test-sync-https.sh`. O script gera TLS efêmero e diretório temporário, excluídos ao terminar. O cliente só confia no certificado no processo de testes. Não publique esse certificado.

## Hospedar
Node 22+; configure VAULT_DIR para armazenamento persistente privado. TLS_CERT/TLS_KEY apontam para certificados legítimos, ou, somente atrás de um proxy de TLS confiável, configure BEHIND_TLS_PROXY=1. HOST=127.0.0.1 por padrão. Em ambiente de contêiner com proxy gerenciado, use HOST=0.0.0.0 e impeça tráfego direto não TLS. A porta padrão é 8443.
O endpoint de saúde é /health. Não disponibilize o diretório VAULT_DIR pelo servidor web. Use um único processo/instância; renomeação atômica de arquivos e revisão são suficientes apenas nesse modelo. A hospedagem pública exige proteção adicional contra abuso, monitoramento e política de retenção. Não use como produção compartilhada sem revisão.
Bancada com até 64 cofres, cerca de 1,4 MB por envelope, expiração de 30 dias sem atualização, limites globais e por IP. Sem promessa de disponibilidade nem recuperação. Atrás de proxy, clientes podem compartilhar o limite IP. Novo código após excluir ou expirar um cofre; o número de revisão reinicia na criação.
