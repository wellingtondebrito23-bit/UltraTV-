# UltraCine Web 1.1 — edição oficial privada para Windows

1. Extraia todos os arquivos do ZIP para uma pasta de sua propriedade.
2. Dê dois cliques em **Abrir-UltraCine-Web.cmd**. O servidor local abrirá a interface no navegador.
3. Mantenha a janela do iniciador aberta. Para encerrar, use Configurações > Encerrar servidor local ou Ctrl+C na janela do iniciador.
4. O aplicativo reutiliza o catálogo ativo e a credencial TMDB Windows (DPAPI) se estiverem disponíveis no mesmo usuário. Caso contrário, utiliza o catálogo incluído e permite ativação local do token. Não envie o token pelo chat.
5. A reprodução depende de fonte autorizada e compatibilidade do navegador; HLS.js é carregado localmente quando incluído. É possível abrir vídeos próprios do computador. Nenhum vídeo é incluído nem hospedado pelo pacote.

O servidor escuta exclusivamente em 127.0.0.1, com sessão aleatória, autenticação de cookie, verificação de Host/Origin, sem CORS e sem proxy para fontes. Não está publicado na internet. Favoritos e progresso são copiados uma vez do perfil desktop correspondente ao catálogo e gravados separadamente; a edição Windows não é modificada. A edição é portátil, com runtime oficial assinado e catálogo privado; os arquivos do pacote UltraCine não possuem assinatura própria de lançamento. Não desative as proteções do Windows.

**Novidades 1.1:** próximo episódio distinto (manual e automático opcional), fontes alternativas, recuperação HLS limitada, tentar novamente, legenda local WebVTT, velocidade e volume persistentes, histórico por recência, proteção contra duas instâncias simultâneas e redução de consultas duplicadas ao TMDB.

Não há hospedagem pública nem sincronização remota; o pacote não envia seu catálogo ao GitHub. Não abra portas do roteador nem desative o firewall para acessar o aplicativo. Para atualização, mantenha a versão anterior como backup e extraia este pacote em uma pasta nova. O perfil é reaproveitado no mesmo usuário Windows.

Dados e imagens disponibilizados pelo TMDB, quando configurado; uso pessoal conforme os termos. This product uses the TMDB API but is not endorsed or certified by TMDB.
