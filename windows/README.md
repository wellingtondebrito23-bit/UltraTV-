# UltraCine Windows 1.0 QA

Edição Windows x64 (Windows 10/11), interface nativa WinForms e LibVLC. Projeto separado da edição Android RC10. Executável self-contained .NET 8; o conjunto portátil possui dependências nativas separadas. Extraia **todos** os arquivos do ZIP e execute UltraCine.exe. Não é necessário instalar o SDK .NET. A execução não requer privilégios administrativos.

- O arquivo privado `catalog.ucatalog` ao lado do executável é importado automaticamente na primeira abertura. Também pode ser importado em Configurações. O banco é validado e instalado em %LOCALAPPDATA%\UltraCine\Windows; os favoritos, progresso e metadados ficam separados por hash do catálogo.
- O catálogo é uma lista de fontes; cada fonte precisa ser autorizada e estar disponível. HTTP requer aprovação explícita por sessão. Não há download de filmes, scraping em massa ou acesso irrestrito às fontes. Arquivos locais próprios ou autorizados podem ser abertos sem catálogo.
- Capas e sinopses: Configurações > Validar e ativar TMDB. Informe a credencial de leitura diretamente no aplicativo; ela é protegida por DPAPI. O app limita a consulta à página de catálogo e aos detalhes, não transmite URLs de reprodução à API, usa cache e rejeita homônimos. A integração depende de credencial, disponibilidade e licença aplicável. Não há garantia de cobertura completa.
- Abertura: configure o intervalo em segundos no player. Próximo episódio e retomada dependem de fonte seekable e identificação de episódio.

## Compilar
`dotnet publish windows/UltraCine.Windows/UltraCine.Windows.csproj -c Release -r win-x64 --self-contained true`
CI Windows: dados e mídia sintéticos. A variante pública não recebe catálogo privado ou credenciais. O pacote privado é montado depois, localmente.

QA, sem assinatura Authenticode nem homologação física. Verifique a origem/assinatura do pacote antes de executar. Não desabilite a proteção do Windows. Bibliotecas de terceiros: THIRD-PARTY.md.
