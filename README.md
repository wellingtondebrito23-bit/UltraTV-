# UltraTV Android / Android TV 0.65-alpha
Aplicativo nativo independente para Android 6+ (alvo 35), Google TV e Android TV, com player AndroidX Media3. A interface usa foco direcional, navegação por toque, tela cheia e launcher de TV. Não depende de uma WebView nem de uma conta de streaming própria. Nenhuma lista comercial ou conteúdo protegido de terceiros está incluído. O servidor web 0.64 permanece separado e não é modificado.

## Compilação
Requisitos: JDK 17, SDK Android 35, Android Gradle Plugin 8.7.3, Gradle 8.9 e FFmpeg. Em um diretório limpo, execute:
```bash
bash scripts/test-core.sh
bash scripts/generate-media.sh
gradle --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest
```
APK experimental: app/build/outputs/apk/debug/app-debug.apk (UltraTV QA 0.65, pacote separado .qa065). Pode coexistir com os APKs 0.63 e 0.64; cada compilação debug pode usar certificado diferente, portanto ainda não é atualização assinada estável. Não é uma versão de distribuição assinada para produção. A workflow GitHub Actions executa os testes puros, restaura por hash SHA-256 as mídias sintéticas da compilação 0.63 aprovada, ou as gera com FFmpeg em caso de indisponibilidade; compila e executa a instrumentação no Android 35. Na branch pública entram apenas código, recursos originais e instruções; o runner recupera somente os 20 arquivos originais de laboratório de um artefato anterior (cache verificado) ou gera novos. A instalação alternativa do FFmpeg tem tempo limite. Em aparelho/emulador conectado: `gradle :app:connectedDebugAndroidTest`.

## Nesta revisão
- Backup cifrado portátil, com favoritos e progresso, leitura autenticada e restauração aditiva. O seletor de arquivos depende do aparelho. Os testes locais cobrem senha errada, adulteração e preservação dos dados; a execução do seletor ainda precisa de QA em aparelho.
- Início com destaque de uma fonte HTTPS autorizada e prateleiras reais; continuar assistindo e favoritos; navegação fixa inferior no celular, lateral Android TV, busca dedicada e menu único de configurações. Nenhuma fonte fictícia adicionada à biblioteca.
- Importação local M3U via seletor de documentos, listas HTTPS e cadastro manual com prévia e autorização.
- Media3 para HTTPS, HLS, DASH e arquivos; para HTTP direto, confirmação por reprodução. O HTTP NÃO é criptografado; HTTPS continua preferêncial. A política de rede permite HTTP tecnicamente, mas o resolvedor de cada player recusa segmentos HTTP por padrão e redirecionamentos entre protocolos são desabilitados. A opção não contorna DRM, CORS de navegadores ou direitos de transmissão.
- Navegação de controle remoto com foco vertical explícito, retorno à aba selecionada ao parar, e gravação final do progresso VOD sem esperar o intervalo do heartbeat.
- Busca, categorias, favoritos, progresso VOD, avanço de episódio restrito ao mesmo lote/grupo, qualidade/áudio/legendas, tela cheia e retentativas limitadas.
- Dados da biblioteca ficam localmente cifrados com AES-GCM e chave do Android Keystore. Sem backup automático de sistema, sem sincronização remota nesta revisão. Desinstalar ou perder a chave pode tornar os dados irrecuperáveis; a integração à sincronização privada web permanece pendente. Backup portátil cifrado disponível a partir do Android 8: salve um arquivo .utvb e guarde sua frase de recuperação. AES-GCM de 256 bits com PBKDF2-HMAC-SHA256, salt e IV aleatórios, sem transmissão para o servidor. Restauração em outro aparelho mediante a frase, sem substituir registros já existentes. A cópia exportada não recupera bibliotecas de versões antigas que nunca exportaram um backup.
- MP4, HLS e DASH sintéticos; os testes instrumentados verificam primeiro quadro e avanço. Testes confirmados localmente: núcleo Java e decodificação FFmpeg. Compilação Android/instrumentação dependem do workflow. Não confundir com testes em aparelhos reais.

A CI também configura uma imagem Android TV 34, executa comandos D-pad e os testes de reprodução. A execução precisa ser conferida no relatório; não equivale a televisão física.

## Limites
Não há APK para Tizen (Samsung), webOS (LG) ou iOS. Não há catálogo ilimitado de canais/filmes; importe apenas fontes próprias ou autorizadas. Integração gerativa CYBERTRON, EPG, múltiplos perfis, multitelas, sincronização web e downloads ainda não foram portados. Android TV/Google TV exigem validação de foco, codecs e controle remoto em dispositivo real.
