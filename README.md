# UltraCine 1.00 RC1 — stress QA adicional (sem alteração no APK de referência)

- A instrumentação agora gera catálogo fictício de 73.304 títulos e 360.494 fontes, com distribuição de categorias equivalente ao volume local. Nenhum endereço real é usado.
- Verifica instalação, paginação de 72 resultados, categorias, busca com acento, próximo episódio, isolamento de perfis e rejeição atômica de arquivo inválido. Registra tempos medidos, sem prometer limites universais.
- Backups cifrados portáteis preservam fontes, favoritos e posição. O histórico de datas/duração permanece local por desenho e o .ucatalog precisa ser reimportado em cada instalação de QA isolada.

# UltraCine 1.00 RC1 — homologação

- Navegação móvel adaptativa, sem esconder categorias: 2, 3 ou 6 colunas conforme espaço e escala de texto. Barra horizontal de Android TV preservada.
- Na presença do catálogo privado, continuar assistindo e explorar catálogo aparecem antes das demais sugestões; títulos retomáveis não são repetidos nas outras prateleiras.
- Medições reais do primeiro quadro em AUTO e QUICK são recolhidas no relatório de instrumentação, sem pressupor ganho universal.
- Nenhuma fonte privada é publicada. A instalação física, catálogo autorizado e metadados oficiais continuam pendentes.

# UltraCine 0.99 — homologação

- Capas locais do catálogo importado reaproveitadas nas buscas e sugestões; cache de miniaturas de até 4 MiB por instância, invalidado em troca de perfil e edição.
- Modo opcional Início rápido: buffer inicial VOD de 750 ms (1000 ms em dispositivos de pouca memória), com seleção preferencial até 1080p. O modo Automático permanece padrão. O tempo real depende da fonte e do aparelho.
- Testes de catálogo, sinopse, navegação e primeiro quadro usam fixtures sintéticas; nenhuma URL real é publicada. Capas e sinopses oficiais requerem fonte autorizada. Instalação física ainda precisa ser validada.

# UltraCine Android / Android TV 0.98-alpha

## Revisão 0.98 r2 — estabilização dos testes de diálogos
- Contagem verificada apenas nas fontes importadas, sem contar os seis exemplos abertos que o aplicativo instala por padrão; confirma favorito pela fonte original.
- As falhas da instrumentação 0.96 em Android envolveram a janela ativa de acessibilidade. A bancada agora inspeciona as janelas reais do aplicativo e seus controles visíveis, com clique no botão verdadeiro; mantém todas as asserções de confirmação HTTP e decodificação.
- Os testes de ajustes e diagnóstico verificam o conteúdo da janela modal, inclusive itens da lista disponíveis por rolagem. Nenhuma confirmação foi removida do aplicativo.


## Revisão 0.97 — busca geral e navegação visual
- A lupa pesquisa também o índice completo de todas as categorias importadas, por nome normalizado; resultados identificam a categoria e evitam repetir fontes já materializadas.
- Cartões locais com gradientes por categoria, borda de foco e hierarquia de títulos; sem apresentar capas ou sinopses fictícias.
- Ao sair de detalhes abertos pelo índice, restaura consulta e foco do cartão na TV após carregar resultados. Respostas assíncronas de telas antigas são descartadas.
- Teste instrumentado adicional abre busca com acento, encontra resultados de categorias diferentes, abre detalhes sem reprodução e confere retorno do foco e da pesquisa.


## Revisão 0.96 — continuidade de episódios
- O player consulta o catálogo local em segundo plano pela fonte exata e classificação; não depende de cinco episódios pré-materializados. Só salva a próxima fonte na biblioteca quando selecionada e mantém histórico/favoritos.
- Avança de episódio N para N+1 na mesma temporada; ao fim da numeração, aceita somente a temporada seguinte com episódio 1 único. Não pula lacunas ou ambiguidades. A confirmação individual de HTTP é mantida.
- A tela de detalhes abre todas as temporadas e episódios do título importado, inclusive além da biblioteca de reprodução. Catálogo e consultas permanecem locais.
- Teste instrumentado adicional com mídia sintética loopback, sem endereços privados: episódio 7→8, próxima temporada, rejeição de lacuna/ambiguidade e confirmação HTTP.


## Revisão 0.95 — navegação sem duplicatas
- Grupos internos do catálogo importado, filtro por grupo e busca dentro da seleção.
- Não duplica fontes materializadas do catálogo importado nas categorias; favoritos e histórico continuam disponíveis. Se o catálogo for removido, as fontes escolhidas mantêm-se na biblioteca.
- Ajustes de mensagem de biblioteca vazia e indicação de catálogo local.


## Revisão 0.94 — catálogo local indexado
- Importar catálogo UltraCine nas Configurações: arquivo privado `.ucatalog` com um banco SQLite validado, até 150 mil títulos e 600 mil fontes, separado da biblioteca cifrada de reprodução.
- Navegação por categorias com 36 títulos por página, busca normalizada, temporadas e episódios. Apenas fontes escolhidas e até cinco episódios consecutivos são inseridos na biblioteca de reprodução (limite existente de 10 mil).
- Catálogo isolado por perfil, sem backup/sincronização automática, não publicado nem incluído no APK. O arquivo de importação não é cifrado. Fontes HTTP continuam exigindo confirmação explícita.
- Correção dos rótulos de episódios em Doramas, Animes e Desenhos; reorganização de episódios numerados e teste de importação, isolamento e rejeição de arquivo inválido.
- Nenhuma transmissão externa é testada pela importação; somente fontes cujo uso o usuário tem autorização.

Aplicativo nativo independente para Android 6+ (alvo 35), Google TV e Android TV, com player AndroidX Media3. A interface usa foco direcional, navegação por toque, tela cheia e launcher de TV. Não depende de uma WebView nem de uma conta de streaming própria. Nenhuma lista comercial ou conteúdo protegido de terceiros está incluído. O servidor web 0.64 permanece separado e não é modificado.

## Revisão 0.93 — painel cinematográfico
- Início com destaque de título existente, ações explícitas de reprodução e detalhes, prateleiras horizontais e progresso real quando a duração é conhecida. Sem autoplay.
- Cabeçalho translúcido com atalhos por ícone, contraste e foco, uma linha na TV e duas no celular; acabamento sem desfoque real para compatibilidade.
- Categorias principais: Filmes, Séries, Desenhos, Animes, Doramas. Esportes, rádio e TV ficam ocultos também nas buscas, favoritos e histórico; registros antigos preservados inclusive no backup.
- Doramas importados por rótulos explícitos, agrupados por temporada/episódio sem misturar séries. Codec nativo e backup aceitam Doramas; clientes anteriores exigem atualização para a nova categoria. Duração local, não sincronizada.
- Ilustrações locais existentes ou capas do responsável; sem títulos fictícios ou lista particular pré-carregada.
- APK QA separado (.qa093).

## Revisão 0.92 — UltraCine
- Marca de interface UltraCine (nome provisório), preservando namespace, formatos do cofre e identidade visual.
- Início separado com sugestões locais (afinidade por categoria, não IA), continuar assistindo por posição e assistidos recentemente por último quadro renderizado. Prateleiras sem repetir o mesmo item; histórico recente permanece local por perfil, não sincronizado.
- Favoritos em botão quadrado com estrela ao lado de Configurações; busca e ajustes compactos no celular, rótulos acessíveis.
- Rádios e TV ao vivo ocultos em todas as vistas e excluídos da nova importação, sem remover registros do cofre.
- Importação de catálogo M3U / M3U8 existente; nenhuma lista particular está incluída. Somente fontes autorizadas.
- APK QA separado (.qa092). Não substitui automaticamente os dados de instalações QA anteriores.

## Revisão 0.91 — somente catálogo
- Filmes como página inicial, Séries, Esportes sob demanda, Desenhos, Animes, Rádios, Minha lista e Continuar.
- TV ao vivo e agenda de canais não aparecem. Dados de canais anteriores ficam preservados no cofre, mas invisíveis no catálogo, busca, favoritos e histórico. A importação exclui fontes reconhecidas como TV ao vivo; consultas automáticas da lista Brasil desativadas.
- Suporte a Android TV / Google TV e Player 2.0 mantidos. Nenhuma fonte comercial incluída.
- Dois CSV idênticos enviados pelo usuário contêm 250 códigos sem URLs nem títulos: nenhum cadastro efetuado, nenhum código consultado ou publicado.
- APK QA separado (.qa091).

## Revisão 0.90 R2 — Player 2.0
- Atalhos Parar e Tela cheia priorizados na barra de controles em telas compactas, preservando as demais opções e o painel principal.
- Foco da barra do player mantém a sobreposição visível no controle remoto.
- Teste de geometria exige que os dois atalhos estejam visíveis sem rolar, em Android e Android TV. QA separado (.qa090r2).
- Reprodução de laboratório, sem fontes comerciais: o suporte a hardware e fontes reais permanece sujeito à validação.

## Revisão 0.89 — servidor de sincronização e preferências
- Servidor HTTPS separado, dedicado exclusivamente ao cofre de biblioteca cifrado por código aleatório; origem preenchida no diálogo. Nenhuma consulta sem ação explícita. Painel web privado permanece separado. Serviço de homologação expira cofres 30 dias após última atualização; sem garantia de disponibilidade, use backup local.
- Idioma de áudio e legendas definidos por perfil, aplicados a cada novo player; seleção de faixa continua disponível quando a fonte possui a faixa. Desativação de legendas, preferência sem idioma forçado por padrão.
- Lista Brasil: mostra última tentativa e último sucesso; se falhar, consulta automática opcional aguarda uma hora e nunca consulta em reprodução ou com proposta pendente. Intervalo diário após sucesso. Não verifica streams em massa, não remove fontes e não importa automaticamente.
- QA separado (.qa089), com 15 verificações adicionais de núcleo e teste novo de instrumentação. Testes e disponibilidade remota devem ser confirmados pelo relatório correspondente. Não há dados operacionais nas bancadas.
- Teste de sincronização pública com dados fictícios: `bash scripts/test-sync-public.sh`. Usa HTTPS validado, cria e exclui somente seu próprio cofre de laboratório.

## Revisão 0.88 — player somente ao escolher mídia
- Catálogo usa toda a largura, inclusive TV ao vivo com canais cadastrados; sem cartão, área preta, título ou controles de reprodução antes de escolher uma fonte.
- Selecionar categoria ou abrir detalhes de outro filme/série encerra a reprodução anterior, sem apagar favoritos ou progresso. Parar/Voltar libera o motor, cancela tentativas e restaura o catálogo. PiP continua opcional para mídia já escolhida.
- Filmes e episódios mantêm tela cheia/paisagem; abrir a capa não inicia a mídia. Rótulo correto para sair da tela cheia.
- Novo teste de instrumentação usa servidor HTTP loopback com o MP4 sintético, confirmação explícita de HTTP, nenhum acesso na abertura, cancelamento, decodificação após clique, parada, troca de aba e filme. Nenhum provedor externo é consultado. CI para Android 15 e Android TV 34, pacote QA separado.

## Revisão 0.87 R2 — launcher Android TV
- Na primeira rodada 0.87 o Android 15 passou 25/25 testes. No emulador Android TV a resolução da atividade LEANBACK funcionou, mas a inicialização por intent implícita MAIN + LEANBACK falhou antes da instrumentação.
- Adicionada categoria DEFAULT ao filtro MAIN/LEANBACK para habilitar esse caminho; o launcher normal e o launcher móvel continuam declarados. A nova rodada exige sucesso da abertura implícita, não a substitui por um teste explícito.
- APK R2 de homologação separado para preservar a instalação anterior. Resultados de Android TV R2 dependem da nova execução.

## Revisão 0.87 — Android TV / Google TV e navegação
- TV sem canais mostra um painel único de importação; elimina busca e contagem inúteis até haver canais. Perfis restritos recebem instrução ao responsável.
- Foco de retorno por identidade do título, episódio ou série, preservando temporada e quantidade visível. Controles de temporada, favoritos e recentes mantêm foco quando reconstruídos.
- VOD abre tela cheia na televisão; Voltar encerra reprodução e devolve foco ao detalhe. No celular permanece paisagem automática.
- Teclas físicas Play/Pause, Stop, avanço/retrocesso em VOD e próximo episódio quando identificado. Nenhum canal alternativo é aberto automaticamente.
- CI inclui resolução do launcher LEANBACK e testes reais do controle remoto em emulador. Lista externa e TV física ainda exigem validação.
 
## Revisão 0.86 — recuperação de reprodução
- Até três reconexões automáticas de nível do aplicativo, espaçadas em 2, 5 e 10 s, para falhas transitórias ou ausência de avanço por 15 s. A fonte não muda. O motor Media3 também pode fazer suas próprias tentativas internas de carregamento.
- Erros de autorização HTTP, fonte removida, excesso de acessos, certificado e formato não provocam ciclos de reconexão do aplicativo. Diagnóstico sem URL/credenciais. Pausa, saída, fim e troca de fonte cancelam tentativas.
- Reconectar retoma posição VOD válida e a janela atual do ao vivo. Orçamento restaurado após 30 s de avanço contínuo. Não reabre canais em massa.
- 29 verificações adicionais do núcleo RecoveryCore. Novo teste de instrumento com MP4 sintético real e reconexão, sem depender de provedores externos.
- A 0.85 passou 21/21 testes em Android 15 e 21/21 em Android TV 34. A 0.86 passou 22/22 em Android 15 e 22/22 em Android TV 34; TVs físicas e lista Brasil ainda não validadas.

## Revisão 0.85 — biblioteca organizada e atualização segura
- Agrupamento visual de canais somente com mesmo lote, identificador tvg-id não vazio, nome normalizado, categoria e grupo. Sem fusão por nome isolado; URLs e favoritos individuais preservados. Escolha explícita da fonte, com host/protocolo sem caminho ou parâmetros. Alternativas no player.
- Consulta opcional da lista fixa Brasil a cada 24 horas, somente aplicativo em primeiro plano, ocioso, com perfil autorizado. A consulta não acessa transmissões e não aplica/remover fontes sem revisão. Preferência e horário por perfil; proposta fica em memória. Importação de BR.m3u local classifica como lista oficial. Sem consulta automática por padrão.
- Retomada só na tela TV ociosa; próximo episódio aparece somente quando existe.
- Novas verificações de núcleo e instrumento; runner de homologação em Android 15/Android TV. Sem validação do provedor real nem Smart TV física.

## Revisão 0.84 — organização sem duplicação
- Barra única TV ao vivo, Filmes, Séries, Esportes, Desenhos, Animes, Rádios, Minha lista, Continuar e Agenda. Gestão de fontes pendentes em Configurações.
- Lista Brasil no estado inicial sem canais e, para atualizar/importar, em Configurações. Filtros de grupo/ordenação e multitelas só quando úteis; recentes pela aba Recentes; último canal durante reprodução quando existe outro canal no histórico.
- Configurações agrupadas por tarefa; um ajuste do player engloba áudio, qualidade, legendas, proporção e velocidade de VOD. Diagnóstico separado. Controle Media3 nativo faz avanço/retrocesso de 10 s; tela cheia já automática no celular.
- Filmes e animações agrupados por metadados de origem, sem copiar fontes ou progressos. Série com uma temporada não repete filtro Todas + Temporada 1. Grupos e catálogos vazios não inventam conteúdo.
- 237 verificações de núcleo passaram localmente; APK/20 testes de instrumentação Android e Android TV em homologação. A lista oficial BR.m3u e streams externos ainda não validados.
- Perfis, guias, backups, sincronização e bibliotecas não foram alterados. A atualização automática de listas, verificação remota de canais e integração Smart TV física exigem homologação adicional.

## Compilação
Requisitos: JDK 17, SDK Android 35, Android Gradle Plugin 8.7.3, Gradle 8.9 e FFmpeg. Em um diretório limpo, execute:
```bash
bash scripts/test-core.sh
bash scripts/generate-media.sh
gradle --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest
```
APK experimental: app/build/outputs/apk/debug/app-debug.apk (UltraTV QA 0.89, pacote separado .qa089). Pode coexistir com os APKs 0.63 a 0.68; cada compilação debug pode usar certificado diferente, portanto ainda não é atualização assinada estável. Não é uma versão de distribuição assinada para produção. A workflow GitHub Actions executa os testes puros, restaura por hash SHA-256 as mídias sintéticas da compilação 0.63 aprovada, ou as gera com FFmpeg em caso de indisponibilidade; compila e executa a instrumentação no Android 35. Na branch pública entram apenas código, recursos originais e instruções; o runner recupera somente os 20 arquivos originais de laboratório de um artefato anterior (cache verificado) ou gera novos. A instalação alternativa do FFmpeg tem tempo limite. Em aparelho/emulador conectado: `gradle :app:connectedDebugAndroidTest`.

## Descoberta e canais recentes 0.80
- Histórico local somente para canais cujo motor de reprodução iniciou de fato, com no máximo 30 exibidos; último canal e filtro de favoritos. Separado por perfil e cifrado com a biblioteca. Histórico excluído de backups e sincronização; pode ser limpo sem apagar favoritos.
- Instrumentação nova para persistência do histórico e navegação real; versão 0.78 aprovada em Android e Android TV, revisão 0.80 aguardando CI.

## Design Cinema 0.78
- Identidade azul-gelo e menu superior horizontal; TV ao vivo tem duas colunas na Android TV (player à esquerda e catálogo/pesquisa à direita); no celular os blocos ficam empilhados.
- Canais ativos são destacados e têm guia associado. Retomadas disponíveis formam uma prateleira na TV. Ultra Vision, Audio, Network e Adaptive acessam os controles reais do motor.
- Novo teste de instrumentação de layout; teste ADB de foco atualizado para esquerda/direita. Compilação da versão 0.78 e homologação visual em emuladores pendentes até a execução da CI. Sem alteração da versão 0.75.

## Funcionalidades preservadas
- Sincronização manual nativa entre aparelhos (Android 8+): Configurações > Sincronizar aparelhos, informar a origem HTTPS compatível e o mesmo código aleatório de 256 bits (43 caracteres), enviar no primeiro aparelho e receber/revisar no segundo. A sessão e o código ficam apenas na memória e são limpos ao trocar de perfil/sair. Usar favoritos/progresso remotos é opcional; fontes locais nunca são apagadas. Envio só altera um cofre existente após receber/revisar sua revisão; conflitos exigem nova consulta. A exclusão remota pede confirmação. Cada perfil não restrito tem sessão separada.
- O cofre contém somente fontes, favoritos, progresso e identificadores de agrupamento, cifrados AES-GCM antes da transmissão, até 1 MB. Sem capas, sinopses, guia EPG ou PIN. Nenhum segredo técnico da hospedagem no APK. HTTPS validado pelo sistema, sem redirecionamentos. O servidor privado de homologação 0.64 permanece intacto e não pode ser acessado pelo APK enquanto exigir autenticação de plataforma. O serviço independente em `sync-relay/` é uma bancada/auto-hospedagem e ainda precisa de origem pública autorizada e persistência.
- Teste TLS local real em `scripts/test-sync-https.sh` com certificado de laboratório, duas sessões, autenticação, conflito de revisão, armazenamento cifrado e remoção de cofre sintético. O certificado e a chave são criados temporariamente no teste e não entram no código nem no APK. O teste de emulador cobre a cifragem/mesclagem no runtime Android, não uma conexão pública real.

- Capas personalizadas e sinopses locais: usuário escolhe imagem própria/licenciada pelo seletor Android e informa texto com até 1.500 caracteres. Imagens de até 8 MB e 16 megapixels são redecodificadas, redimensionadas a até 640 px e comprimidas em JPEG (até 240 KB). Não são copiadas as imagens originais, metadados EXIF ou URLs de imagens da lista M3U. A abertura do catálogo não aciona rede para capas.
- Metadados cifrados e isolados por perfil, em arquivos atômicos AES-GCM separados da biblioteca; identificação por SHA-256 da fonte ou série do mesmo lote. Até 256 registros de apresentação por perfil nesta revisão. Capas editáveis nas páginas de filme/série e exibidas também nas prateleiras da página inicial. Perfil restrito não pode editar. A sinopse e a capa não integram ainda o backup portátil nem a sincronização; são locais ao aparelho. Ao remover a última fonte que usa uma apresentação, tenta remover os metadados locais e preserva os compartilhados por episódios restantes. O carregamento de miniaturas usa uma fila limitada de 32 tarefas.
- Testes locais do formato e isolamento de identidade; instrumentação para decodificação real de imagem, cifragem por perfil e renderização no Android/Android TV. O seletor de arquivos precisa ser verificado no dispositivo.
- Catálogo indexado por texto normalizado e ordenação alfabética, reutilizado entre pesquisas; favoritos/progresso permanecem dinâmicos, o índice é reconstruído após importação, remoção e troca de perfil. Filtros por grupo e favoritos, detalhes de filme/episódio antes de reproduzir e temporadas agrupadas quando existe notação reconhecida.
- Séries agrupadas por título, grupo e originador do lote; reconhece S01E02/T01EP02/1x02/Temporada 1 Episódio 2. Episódios avulsos continuam acessíveis. Próximo episódio exige mesmo lote, grupo e temporada, sem ambiguidade. Não inventa capas, temporadas ou sinopses. Reimportações seletivas do mesmo arquivo exato usam o mesmo hash SHA-256 como identificador local (arquivos alterados permanecem separados).
- A bancada de 10 mil entradas mede a construção e 50 consultas em memória; não é teste de Smart TV física.
- Agenda de TV ao vivo de 24 horas, construída somente a partir de canais da biblioteca ativa e do XMLTV correspondente; filtros Agora / Esportes / Todos, pesquisa e abertura do canal. Mostra até 200 programas. Canais duplicados pelo mesmo ID priorizam a variante favorita. Não fornece eventos, listas nem mídia de terceiros.
- Área de rádios e player de áudio separado, com pausa, reprodução e seleção de faixas. Atalhos no início do celular e abas adicionais na navegação de TV. O áudio WAV sintético é gerado na CI, não é uma emissora.
- Protocolo de sincronização nativo separado do web, sem interoperabilidade de dados entre os formatos.
- CI autoriza cache de dependências da branch de QA e usa somente endpoints oficiais HTTPS do Maven Central, com uma retentativa limitada.

- Perfis locais (até 8) com biblioteca, favoritos, progresso e guia independentes, cifrados por Android Keystore. O perfil Principal mantém o caminho e o formato anterior. PIN do responsável com 6–12 dígitos, PBKDF2, salt aleatório e bloqueio progressivo persistido. Perfil restrito recebe somente fontes HTTPS escolhidas explicitamente pelo responsável: não importa fontes, backups ou guias, nem sai do perfil sem PIN. Não deduz classificação etária nem garante conteúdo adequado em transmissões que mudam; não substitui o controle parental do aparelho. Funcionalidade protegida disponível a partir do Android 8. Não há recuperação do PIN nem sincronização de perfis nesta revisão. O backup portátil inclui somente a biblioteca do perfil ativo não restrito.

- Indexação binária de horários e deduplicação de programas idênticos. Teste local sintético de 10 mil programas; a bancada não equivale a um benchmark em Smart TV.
- Janela flutuante (Picture-in-Picture) no Android móvel 8+ apenas quando o aparelho declara o recurso. Ativação explícita durante reprodução; mantém somente vídeo e restaura os controles ao voltar. A edição televisão oculta esse recurso, conforme restrições de reprodução de mídia da plataforma Android TV. Multitelas internas para dois canais ao vivo HTTPS selecionados do perfil ativo, com áudio exclusivo, reconexão por tela, limite de resolução 720p e liberação de ambos os players ao sair. Depende de dois decodificadores disponíveis e permissão do provedor; dispositivos de pouca RAM são bloqueados. Validação instrumentada concorrente pendente. A entrada e continuidade no PiP precisam da instrumentação em emulador compatível e de testes físicos.

- Guia EPG de XMLTV UTF-8, arquivo XML ou GZIP e endereço HTTPS autorizado. A versão 0.66 aceita fontes de até 8 MB (antes e após descompactação), 5.000 canais e 50.000 programas; DTD canônico xmltv.dtd é ignorado sem acesso externo e outros DTDs/entidades são rejeitados. Identificador tvg-id exato tem prioridade; na ausência dele, associação por nome somente se única. Horários em UTC quando não há fuso declarado, offsets numéricos; programas sem início e fim utilizáveis são ignorados. Mostra Agora / A seguir, programação futura, filtro por grupos e ordenação alfabética ou favoritos primeiro. Cache local sanitizado cifrado com Android Keystore; atualização manual, endereço HTTPS mantido somente na sessão. Importar guia não cadastra fontes de vídeo. Não há programação ou catálogo pronto de emissoras.
- O backup v2 inclui tvg-id e esta edição lê backups v1 da 0.65. O cache EPG não é parte do backup portátil; importe-o novamente em outro aparelho. A migração continua aditiva e depende de exportar na versão anterior antes de desinstalar.

- Backup cifrado portátil, com favoritos e progresso, leitura autenticada e restauração aditiva. O seletor de arquivos depende do aparelho. Os testes locais cobrem senha errada, adulteração e preservação dos dados; a execução do seletor ainda precisa de QA em aparelho.
- Início com destaque de uma fonte HTTPS autorizada e prateleiras reais; continuar assistindo e favoritos; navegação fixa inferior no celular, lateral Android TV, busca dedicada e menu único de configurações. Nenhuma fonte fictícia adicionada à biblioteca.
- Importação local M3U via seletor de documentos, listas HTTPS e cadastro manual com prévia e autorização.
- Importar lista extensa (arquivo M3U UTF-8 local, até 200 MB / 1 milhão de registros / 32 KiB por linha): leitura em fluxo, filtro obrigatório por nome/grupo ou categoria, contagem de registros HTTP/HTTPS/inválidos, limite de 1.000 novas fontes por lote e deduplicação contra o lote e biblioteca; confirmação em duas etapas. HTTPS por padrão, HTTP opcional somente para fonte autorizada, com confirmação individual antes da reprodução. Não abre nem testa transmissões durante a análise. Mantém limite total de 10 mil. A contagem de correspondências e fora do lote é bruta, não uma contagem de URLs únicas além do lote. Não importa arquivos ZIP nem APKs, e não inclui catálogos de terceiros. O teste sintético usa 320 mil entradas, sem URLs reais.
- PiP: ocultação imediata da navegação após a entrada aceita e verificação da transição por condição, não por espera fixa. Revalidação no emulador pendente.
- Media3 para HTTPS, HLS, DASH e arquivos; para HTTP direto, confirmação por reprodução. O HTTP NÃO é criptografado; HTTPS continua preferêncial. A política de rede permite HTTP tecnicamente, mas o resolvedor de cada player recusa segmentos HTTP por padrão e redirecionamentos entre protocolos são desabilitados. A opção não contorna DRM, CORS de navegadores ou direitos de transmissão.
- Navegação de controle remoto com foco vertical explícito, retorno à aba selecionada ao parar, e gravação final do progresso VOD sem esperar o intervalo do heartbeat.
- Busca, categorias, favoritos, progresso VOD, avanço de episódio restrito ao mesmo lote/grupo, qualidade/áudio/legendas, tela cheia e retentativas limitadas.
- Dados da biblioteca ficam localmente cifrados com AES-GCM e chave do Android Keystore. Sem backup automático de sistema; sincronização remota manual requer um endereço HTTPS compatível. Desinstalar ou perder a chave pode tornar os dados irrecuperáveis; a integração à sincronização privada web permanece pendente. Backup portátil cifrado disponível a partir do Android 8: salve um arquivo .utvb e guarde sua frase de recuperação. AES-GCM de 256 bits com PBKDF2-HMAC-SHA256, salt e IV aleatórios, sem transmissão para o servidor. Restauração em outro aparelho mediante a frase, sem substituir registros já existentes. A cópia exportada não recupera bibliotecas de versões antigas que nunca exportaram um backup.
- MP4, HLS e DASH sintéticos; os testes instrumentados verificam primeiro quadro e avanço. Testes confirmados localmente: núcleo Java e decodificação FFmpeg. Compilação Android/instrumentação dependem do workflow. Não confundir com testes em aparelhos reais.

A CI também configura uma imagem Android TV 34, executa comandos D-pad e os testes de reprodução. A execução precisa ser conferida no relatório; não equivale a televisão física.

## Limites
Não há APK para Tizen (Samsung), webOS (LG) ou iOS. Não há catálogo ilimitado de canais/filmes; importe apenas fontes próprias ou autorizadas. Integração gerativa CYBERTRON, sincronização web e downloads ainda não foram portados. Android TV/Google TV exigem validação de foco, codecs e controle remoto em dispositivo real.

### 0.75: modos de reprodução e diagnóstico local
- Preferência por aparelho (sem envio em backup/sync): automático, equilibrado (1080p/6 Mbps) ou economia (480p/1,2 Mbps), aplicável na próxima reprodução. A seleção manual continua disponível. Uma fonte única pode superar a preferência.
- Aparelhos de pouca memória: preferência até 720p (ou menor), buffer com meta reduzida; multitelas usa meta de 16 MiB por player. As metas de buffer não representam limite de RAM do processo.
- Diagnóstico sem URL, credencial ou envio de telemetria: estado, resolução, bitrate da faixa, buffer disponível, recarregamentos, reconexões e código do último erro.
- Testes de política e instrumentação HLS com economia ativada; desempenho e consumo real em TVs físicas ainda precisam ser medidos.

## 0.81 QA — mobile e catálogo aberto
- Painel compacto, altura do vídeo proporcional à janela, linha única de controles no celular e layout dividido em paisagem para TV ao vivo.
- Filmes, séries e animação sob demanda: player em paisagem no Android móvel, retornando à orientação anterior ao parar. Android TV mantém a orientação nativa. Seletor de qualidade, áudio, legendas e avanço preservados.
- Catálogo inicial com três curtas e dois episódios de Caminandes em HTTPS, com atribuição Creative Commons no detalhe. O catálogo padrão é aditivo em perfis não restritos; as fontes e os dados locais existentes têm prioridade. Não inclui filmes comerciais sem autorização. Disponibilidade da mídia remota e compatibilidade de codec dependem do aparelho; fixtures locais são sintéticas e usadas somente em QA.
- APK QA usa identificador separado para proteger instalações anteriores; não substitui dados da versão instalada.

## 0.83 QA — organização visual
- Cabeçalho de seção e contagem separados; navegação horizontal com menos bordas, mantendo foco do controle remoto.
- Cartões com título e contagem compacta de temporadas/episódios, descrição de acessibilidade integral, e marcador de reprodução quando a capa não existe.
- Ação Assistir com cor primária, créditos e ferramentas secundárias abaixo; filtros não aparecem quando não têm efeito.
- Não altera fontes, dados do usuário, licenças nem funcionamento de reprodução.
- Testes de apresentação adicionais; APK dedicado à homologação.

## 0.90 — UltraTV Player 2.0 (QA)
- Preserva catálogo e navegação; a janela de reprodução só aparece após seleção explícita.
- Modo cinema com barra de ações sobreposta, controles nativos de mídia e ocultação automática; janela compacta conserva catálogo.
- Preferências por perfil: formato original/zoom proporcional, tamanho de legendas, velocidade VOD, gestos opcionais e próximo episódio automático.
- Gestos no celular em tela cheia: toque duplo retrocede/avança 10 s no VOD; arraste vertical à esquerda ajusta brilho da janela e à direita o volume de mídia; acessibilidade por exploração de toque respeitada.
- Buffer separado para TV ao vivo; controles canal anterior/próximo, retorno ao vivo quando seekable, guia da transmissão e seleção explícita de fontes.
- Diagnóstico local com tempo até primeira imagem, estimativa de banda e quadros descartados; fallback de decodificador quando suportado.
- Sessão de mídia para teclas e controles do Android enquanto o player está ativo; pausa em segundo plano preservada.
- Recursos dependentes do provedor/hardware (DVR, HDR/4K/HEVC, Cast, marcações de introdução, prévias de cenas) exigem fontes e dispositivos compatíveis. Não promete disponibilidade destes recursos em qualquer mídia. 

## 1.00 RC2 QA — importação Android TV
- Se o seletor OPEN_DOCUMENT não estiver disponível, tenta GET_CONTENT. Também aceita compartilhamento explícito de arquivo `.ucatalog` pelo gerenciador de arquivos (MIME próprio ou ZIP/binário com nome `.ucatalog`). A confirmação do perfil administrador é obrigatória; apenas URIs content:// são aceitas; nenhuma mídia é acessada. O catálogo anterior permanece se a validação falhar. O painel principal não muda.
- Mantido o ID QA100 para continuidade de testes; builds assinados com chaves de depuração diferentes podem exigir instalação limpa. Não é uma assinatura oficial.

## 1.00 RC3 QA — instalação sem substituir RC1/RC2
- A RC3 usa o identificador separado `br.com.ultratv.nativeapp.qa101` e nome visual UltraCine QA 1.00 RC3. RC1 e RC2 usam QA100. A separação permite instalar a nova edição ao lado da antiga, mesmo com certificados de depuração diferentes. Não copie dados internos entre apps.
- Para transferir fontes, favoritos e posição: na versão anterior exporte backup cifrado, mantenha o arquivo e sua senha fora do APK, importe-o nas configurações da RC3 e reimporte o arquivo de catálogo .ucatalog autorizado. O arquivo de catálogo é separado do backup. Datas/duração e determinadas preferências permanecem locais.
- O pipeline instala a RC2 aprovada e a RC3 no mesmo emulador, prova que ambos os pacotes existem e que um marcador privado **sintético** da RC2 foi preservado. Não toca em aparelhos reais.
- O APK QA não é a distribuição definitiva. A assinatura definitiva requer chave estável administrada privadamente, sem incluir credenciais no repositório.

## 1.00 RC4 — correção de manifesto para distribuição
- O atributo supportsPictureInPicture tem valor constante true no manifesto, conforme exigência do lint Android. A aplicação mantém a proteção em tempo de execução: pipSupported() exige aparelho não-TV, API >= 26 e recurso PiP disponível. Não há entrada automática em PiP.
- QA RC4 usa identificador isolado QA102. A distribuição usa br.com.ultratv.nativeapp e continua sem assinatura no GitHub. A chave será criada/guardada exclusivamente pelo titular com o kit local.

## 1.00 RC5 — catálogo do usuário visível e importação direta
- Início, Filmes, Séries e demais categorias mostram ação Importar meu catálogo quando o perfil administrador ainda não importou .ucatalog. O aviso desaparece após importação válida. Títulos do catálogo importado passam à frente das fontes de demonstração nas categorias, e a contagem persistente é exibida sem confundir paginação com quantidade total.
- O arquivo fornecido pelo usuário permanece privado e separado do APK/repositório. Para ver o catálogo, importa-se o arquivo local uma vez na instalação. Não há download automático nem acesso à transmissão durante importação.

## 1.00 RC6 — edição privada opcional, sem dados no repositório
- Um APK privado pode conter o asset ultracine-private/catalog.ucatalog, carregado uma vez no perfil titular, localmente e sem consultar as transmissões. Sem esse asset, a versão pública mantém importação manual. Não se substitui catálogo já existente nem se reinstala um catálogo apagado voluntariamente após a primeira importação. O arquivo real nunca entra na branch ou no CI; os testes usam apenas uma base sintética.


## 1.00 RC8 — cobertura de metadados, abertura e prévias
- Consulta TMDB exata e limitada a quatro páginas completas, sem adivinhar títulos ambíguos. Reconhece mais etiquetas de qualidade, recupera sinopse/capa em inglês quando necessário, mostra elenco, duração e temporadas, preserva metadados locais e usa cache anterior identificado durante falhas de rede. Nenhum token, URL de fonte ou catálogo privado integra a CI.
- Consulta apenas cartões visíveis; cancela tarefas de cartões desmontados. Trailer oficial do TMDB é aberto por ação explícita no aplicativo/navegador do provedor; não há download, captura ou extração de vídeo.
- Prévia local por título: escolha MP4/WebM/MKV próprio/autorizado com seletor Android. Reprodução automática no detalhe quando visível, sem áudio, no máximo 20 s; interrompe ao sair ou começar a reprodução principal. Preferência desativável por perfil. A prévia não tem acesso a URLs de outros arquivos ou rede e não entra em backup/sync.
- Botão Pular abertura sobre o vídeo, mesmo sem os controles. Pulo automático é opcional por série, só após confirmação do intervalo e no início dele, uma vez durante a sessão de reprodução; não há reconhecimento automático da abertura. O APK QA106 é separado da RC7 QA105.
- Testes adicionais de matching com múltiplas páginas, trailers sintéticos, limites de pulo automático, reprodução de prévia local sintética sem áudio e regressão Android/TV. Não significam validação do provedor real ou catálogo privado.


## UltraCine 1.00 RC9 — validação de metadados e associação precisa

- A ativação do TMDB verifica a credencial em `GET /3/configuration` (HTTPS, Bearer, sem título/fonte) antes de cifrá-la. Um token inválido ou serviço indisponível não substitui a credencial anterior. O teste da conexão salva não revela a chave.
- As configurações distinguem o catálogo importado das contagens **do cache local**: registros consultados, identificados, com capa, identificados sem capa e sem correspondência. A cobertura real de todo o acervo não é inferida.
- Nos detalhes, a associação manual por ID TMDB mostra o título/ano retornado e exige confirmação. Usa a identidade local do item para não misturar homônimos, mantém o tipo filme/série e rejeita conteúdo adulto. Remove/atualiza apenas os dados de apresentação; nenhuma fonte é modificada.
- As séries importadas também apresentam detalhes antes das temporadas mesmo sem token; as prévias locais continuam opcionais e somente de arquivos autorizados.
- A versão de QA `br.com.ultratv.nativeapp.qa107` é independente da RC8. A CI testa coexistência com o APK público de teste da RC8 (SHA-256 fixado), com dados sintéticos e sem o catálogo real/credenciais. São esperados 42 testes instrumentados por emulador e 1 teste de catálogo sintético embutido.
- TMDB exige atribuição e, para utilização comercial, licença aplicável. Não distribuir sem conferir os requisitos de uso, incluindo o logotipo oficial aprovado.

## UltraCine 1.00 RC10 — resiliência de capas e informações

- As consultas classificam resultados exatos, ausência confirmada, homônimos, buscas amplas e respostas incompletas; apenas uma ausência confirmada entra no cache negativo.
- A atualização manual no detalhe ignora a validade do cache, mas respeita os intervalos de proteção do serviço. Durante falhas transitórias, dados já consultados são identificados como cache; uma falha parcial não elimina a capa ou as informações da mesma obra confirmada.
- Cache SQLite atualizado sem perder vínculos manuais: metadados novos armazenam ID do provedor para impedir reaproveitamento de capas de obras diferentes. As antigas entradas negativas são invalidadas para repetir consultas com a lógica nova.
- Tratamento de campos JSON nulos, espera curta em falhas de conexão e isolamento de bloqueios de autorização por perfil. As consultas permanecem limitadas às telas visíveis; não acessam fontes de reprodução. Fila com 48 posições, quatro reservadas para consultas explícitas, prioriza detalhes/configurações sem descartar tarefas já agendadas.
- QA independente `br.com.ultratv.nativeapp.qa108`, versionCode 109. A CI foi preparada para verificar coexistência com a RC9 e 44 testes instrumentados + 1 teste de catálogo sintético por emulador. Não publicar credenciais, APK privado, acervo ou chaves.
- Resultados de testes sintéticos não demonstram cobertura real de capas; a integração autorizada requer token válido inserido pelo usuário e verificação no dispositivo.
