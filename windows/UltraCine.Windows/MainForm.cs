using System.Drawing.Drawing2D;
using System.Diagnostics;
namespace UltraCine.Windows;

internal static class Theme
{
    public static readonly Color Background=Color.FromArgb(9,17,28),Surface=Color.FromArgb(17,30,44),Panel=Color.FromArgb(24,43,61),Accent=Color.FromArgb(111,192,244),Text=Color.FromArgb(230,240,249),Muted=Color.FromArgb(153,181,205);
    public static Button Button(string text,bool primary=false)=>new(){Text=text,AutoSize=true,MinimumSize=new Size(0,38),FlatStyle=FlatStyle.Flat,BackColor=primary?Accent:Panel,ForeColor=primary?Color.FromArgb(8,28,42):Text,Margin=new Padding(3),Padding=new Padding(12,4,12,4),UseVisualStyleBackColor=false,FlatAppearance={BorderSize=0}};
    public static Label Label(string text,int size=12,bool bold=false)=>new(){Text=text,AutoSize=true,Font=new Font("Segoe UI",size,bold?FontStyle.Bold:FontStyle.Regular),ForeColor=Text,Margin=new Padding(0,4,0,4)};
}
internal sealed class MainForm : Form
{
    readonly string root;
    readonly Catalog catalog;
    readonly TokenStore token;
    Metadata? metadata;
    UserState state=new();
    string stateFile="";
    readonly TextBox search=new(){Width=260,PlaceholderText="Buscar filmes, séries, animes...",BackColor=Theme.Panel,ForeColor=Theme.Text,BorderStyle=BorderStyle.FixedSingle,Margin=new Padding(12,8,8,8),Font=new Font("Segoe UI",12)};
    readonly Label section=Theme.Label("Início",22,true),summary=Theme.Label("",10);
    readonly FlowLayoutPanel nav=new(){Dock=DockStyle.Top,Height=52,WrapContents=false,AutoScroll=true,BackColor=Theme.Surface,Padding=new Padding(12,4,8,0)};
    readonly Panel body=new(){Dock=DockStyle.Fill,BackColor=Theme.Background};
    readonly FlowLayoutPanel cards=new(){Dock=DockStyle.Fill,AutoScroll=true,WrapContents=true,Padding=new Padding(24,8,24,14),BackColor=Theme.Background};
    readonly FlowLayoutPanel pageBar=new(){Dock=DockStyle.Bottom,Height=55,Padding=new Padding(24,5,10,0),WrapContents=false,BackColor=Theme.Surface};
    readonly Button prev=Theme.Button("‹ Anterior"),next=Theme.Button("Próxima ›");
    readonly Label pageText=Theme.Label("Página 1",11);
    readonly System.Windows.Forms.Timer debounce=new(){Interval=280};
    readonly Dictionary<string,Button> tabs=new();
    string category="Início";int page;
    CancellationTokenSource? request;bool closing;long generation;
    internal bool CatalogUiReady=>cards.Controls.Count>0&&summary.Text.Contains("títulos no catálogo");
    public MainForm(string? localRoot=null)
    {
        root=localRoot??Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"UltraCine","Windows");
        Directory.CreateDirectory(root);catalog=new Catalog(Path.Combine(root,"catalog.sqlite"));token=new TokenStore(Path.Combine(root,"tmdb.dpapi"));
        Text="UltraCine para Windows · 1.0 QA2";StartPosition=FormStartPosition.CenterScreen;MinimumSize=new Size(850,620);Size=new Size(1250,820);
        BackColor=Theme.Background;ForeColor=Theme.Text;Font=new Font("Segoe UI",10);
        var top=new FlowLayoutPanel{Dock=DockStyle.Top,Height=64,WrapContents=false,AutoScroll=true,BackColor=Theme.Surface,Padding=new Padding(16,9,0,0)};
        var logo=Theme.Label("▶  UltraCine",21,true);logo.ForeColor=Theme.Accent;logo.Margin=new Padding(0,4,20,2);top.Controls.Add(logo);top.Controls.Add(search);
        var local=Theme.Button("Abrir arquivo");local.Click+=(_,_)=>PlayLocal();top.Controls.Add(local);
        var settings=Theme.Button("Configurações");settings.Click+=(_,_)=>Settings();top.Controls.Add(settings);
        var header=new Panel{Dock=DockStyle.Top,Height=84,Padding=new Padding(24,8,24,4),BackColor=Theme.Background};
        section.Location=new Point(24,8);summary.Location=new Point(26,48);summary.ForeColor=Theme.Muted;header.Controls.Add(section);header.Controls.Add(summary);
        pageBar.Controls.Add(prev);pageBar.Controls.Add(pageText);pageBar.Controls.Add(next);
        Controls.Add(body);Controls.Add(pageBar);Controls.Add(header);Controls.Add(nav);Controls.Add(top);
        foreach(string tab in new[]{"Início","Filmes","Séries","Desenhos","Animes","Doramas","Continuar assistindo","Favoritos"})
        {
            var b=Theme.Button(tab);b.Click+=(_,_)=>{category=tab;page=0;search.Text="";ShowCatalog();};nav.Controls.Add(b);tabs[tab]=b;
        }
        prev.Click+=(_,_)=>{if(page>0){page--;ShowCatalog();}};next.Click+=(_,_)=>{page++;ShowCatalog();};
        search.TextChanged+=(_,_)=>{debounce.Stop();debounce.Start();};debounce.Tick+=(_,_)=>{debounce.Stop();page=0;ShowCatalog();};
        FormClosing+=(_,_)=>{closing=true;request?.Cancel();debounce.Stop();SaveState();};
        FormClosed+=(_,_)=>{debounce.Dispose();metadata?.Dispose();request?.Dispose();};
        Shown+=async(_,_)=>{if(!catalog.Ready){var bundled=Path.Combine(AppContext.BaseDirectory,"catalog.ucatalog");if(File.Exists(bundled)){await ImportCatalog(bundled,false);return;}}LoadCatalogState();ShowCatalog();};
    }
    void LoadCatalogState()
    {
        if(!catalog.Ready)return;
        string key=catalog.Fingerprint();stateFile=Path.Combine(root,"profiles",key,"state.json");state=UserState.Load(stateFile);
        metadata?.Dispose();metadata=new Metadata(token,Path.Combine(root,"profiles",key,"metadata"));
    }
    void SaveState(){try{if(stateFile!="")state.Save(stateFile);}catch{}}
    void ResetBody(Control? replacement=null)
    {
        foreach(Control c in body.Controls.Cast<Control>().ToArray()){body.Controls.Remove(c);if(c!=cards)c.Dispose();}
        if(replacement!=null)body.Controls.Add(replacement);
    }
    void ClearCards()
    {
        foreach(Control c in cards.Controls.Cast<Control>().ToArray()){cards.Controls.Remove(c);c.Dispose();}
    }
    (long id,CancellationToken ct) NewRequest()
    {
        request?.Cancel();request?.Dispose();request=new CancellationTokenSource();return(++generation,request.Token);
    }
    bool Active(long id,CancellationToken ct)=>!closing&&!ct.IsCancellationRequested&&id==generation;
    async void ShowCatalog()
    {
        var (id,ct)=NewRequest();
        section.Text=category;summary.Text="Carregando...";pageBar.Visible=true;pageText.Text="Página "+(page+1);
        foreach(var pair in tabs){pair.Value.BackColor=pair.Key==category?Theme.Accent:Theme.Panel;pair.Value.ForeColor=pair.Key==category?Theme.Background:Theme.Text;}
        ClearCards();ResetBody(cards);prev.Enabled=page>0;next.Enabled=false;
        if(!catalog.Ready)
        {
            summary.Text="Importe seu catálogo para começar.";
            var b=Theme.Button("Importar catálogo autorizado",true);b.Click+=(_,_)=>ChooseImport();cards.Controls.Add(b);return;
        }
        string mapped=category=="Desenhos"?"Infantil":category;
        IReadOnlyCollection<long>? filter=null;
        if(category=="Favoritos"){filter=state.Favorites.ToArray();mapped="Todos";}
        if(category=="Continuar assistindo"){filter=state.Recent.Keys.ToArray();mapped="Todos";}
        string q=search.Text.Trim();int requestedPage=page;
        try
        {
            var result=await Task.Run(()=>{var counts=catalog.Counts();var rows=catalog.List(mapped,q,requestedPage,filter,30);return(counts,rows);},ct);
            if(!Active(id,ct))return;
            summary.Text=$"{result.counts.Titles:N0} títulos no catálogo · {result.counts.Sources:N0} fontes registradas";
            if(result.rows.Count==0){cards.Controls.Add(Theme.Label("Nenhum título nesta seleção.",13));return;}
            next.Enabled=result.rows.Count==30;
            var pending=new List<(TitleRow Title,PictureBox Image,Label Fallback)>();
            foreach(var title in result.rows)
            {
                var panel=new Panel{Width=175,Height=278,BackColor=Theme.Surface,Margin=new Padding(8),Cursor=Cursors.Hand};
                var pic=new PictureBox{Width=159,Height=206,Location=new Point(8,8),SizeMode=PictureBoxSizeMode.Zoom,BackColor=Theme.Panel,Cursor=Cursors.Hand};
                var label=new Label{Text=title.Name,Location=new Point(8,218),Size=new Size(159,45),ForeColor=Theme.Text,Font=new Font("Segoe UI",10,FontStyle.Bold),AutoEllipsis=true};
                var placeholder=new Label{Text=title.Name,BackColor=Theme.Panel,ForeColor=Theme.Muted,Font=new Font("Segoe UI",13,FontStyle.Bold),TextAlign=ContentAlignment.MiddleCenter,Padding=new Padding(8),Dock=DockStyle.Fill,AutoEllipsis=true};
                pic.Controls.Add(placeholder);panel.Controls.Add(pic);panel.Controls.Add(label);cards.Controls.Add(panel);
                panel.Click+=(_,_)=>ShowDetails(title);pic.Click+=(_,_)=>ShowDetails(title);placeholder.Click+=(_,_)=>ShowDetails(title);label.Click+=(_,_)=>ShowDetails(title);
                int manualId=state.MetadataLinks.GetValueOrDefault(title.Id);
                var known=metadata?.Cached(title.Id,manualId);bool displayed=known?.PosterPath!=null&&SetImage(pic,known.PosterPath);
                if(displayed)placeholder.Visible=false;
                if(Metadata.Eligible(title)&&(!displayed||metadata?.NeedsRefresh(title,manualId)==true))pending.Add((title,pic,placeholder));
                pic.Disposed+=(_,_)=>pic.Image?.Dispose();
            }
            // Load only the current visible page, sequentially; detail navigation cancels pending requests.
            if(metadata?.Enabled==true)
            {
                var service=metadata;
                foreach(var (title,pic,fallback) in pending)
                {
                    if(!Active(id,ct))break;
                    if(!service.CanQuery){summary.Text+=" · "+service.ConnectionNotice;break;}
                    var info=await service.Lookup(title,false,state.MetadataLinks.GetValueOrDefault(title.Id),ct);
                    if(Active(id,ct)&&!pic.IsDisposed)
                    {
                        if(info.PosterPath!=null&&SetImage(pic,info.PosterPath))fallback.Visible=false;
                        else if(info.Id==0){var previous=pic.Image;pic.Image=null;previous?.Dispose();fallback.Visible=true;}
                    }
                }
            }
        }
        catch(OperationCanceledException){}
        catch{if(Active(id,ct))summary.Text="Não foi possível consultar o catálogo. Tente importar novamente.";}
    }
    static bool SetImage(PictureBox picture,string path)
    {
        try
        {
            using var stream=File.OpenRead(path);using var image=Image.FromStream(stream,true,true);var bitmap=new Bitmap(image);
            var old=picture.Image;picture.Image=bitmap;old?.Dispose();return true;
        }
        catch{return false;}
    }
    async void ShowDetails(TitleRow title)
    {
        if(!catalog.Ready)return;
        var(id,ct)=NewRequest();section.Text=title.Name;summary.Text=title.Category+(title.Seasons>0?$" · {title.Seasons} temporada(s) · {title.Episodes} episódio(s)":"");pageBar.Visible=false;
        var view=new FlowLayoutPanel{Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,WrapContents=false,AutoScroll=true,Padding=new Padding(24,4,24,16),BackColor=Theme.Background};
        ResetBody(view);
        var back=Theme.Button("‹ Voltar ao catálogo");back.Click+=(_,_)=>ShowCatalog();view.Controls.Add(back);
        var infoPanel=new TableLayoutPanel{ColumnCount=2,RowCount=1,Width=Math.Max(680,body.Width-72),Height=310,BackColor=Theme.Surface,Padding=new Padding(12)};
        infoPanel.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute,195));infoPanel.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,100));
        var poster=new PictureBox{Dock=DockStyle.Fill,SizeMode=PictureBoxSizeMode.Zoom,BackColor=Theme.Panel};poster.Disposed+=(_,_)=>poster.Image?.Dispose();
        var right=new FlowLayoutPanel{Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,WrapContents=false,AutoScroll=true,Padding=new Padding(16,6,12,0)};
        var heading=Theme.Label(title.Name,20,true);heading.MaximumSize=new Size(Math.Max(420,infoPanel.Width-235),0);
        var facts=Theme.Label("",11);facts.ForeColor=Theme.Accent;facts.MaximumSize=new Size(Math.Max(390,infoPanel.Width-255),0);
        var description=Theme.Label("Buscando informações...",12);description.MaximumSize=new Size(Math.Max(390,infoPanel.Width-255),0);
        var actions=new FlowLayoutPanel{AutoSize=true,WrapContents=true};
        var refresh=Theme.Button("Atualizar capa e informações");var manual=Theme.Button("Vincular ID TMDB");var favorite=Theme.Button(state.Favorites.Contains(title.Id)?"★ Favorito":"☆ Favoritar");
        favorite.Click+=(_,_)=>{if(!state.Favorites.Add(title.Id))state.Favorites.Remove(title.Id);favorite.Text=state.Favorites.Contains(title.Id)?"★ Favorito":"☆ Favoritar";SaveState();};
        actions.Controls.Add(refresh);actions.Controls.Add(manual);actions.Controls.Add(favorite);
        right.Controls.Add(heading);right.Controls.Add(facts);right.Controls.Add(description);right.Controls.Add(actions);infoPanel.Controls.Add(poster,0,0);infoPanel.Controls.Add(right,1,0);view.Controls.Add(infoPanel);
        void ShowMeta(MetaInfo item){if(!Active(id,ct)||poster.IsDisposed)return;
            facts.Text=item.Facts??"";description.Text=item.Description+(item.Notice!=""?"\n"+item.Notice:"");
            if(item.PosterPath!=null)SetImage(poster,item.PosterPath);
            else if(item.Id==0){var previous=poster.Image;poster.Image=null;previous?.Dispose();}
        }
        async Task Reload(bool force)
        {
            if(metadata==null)return;refresh.Enabled=false;
            try{var item=await metadata.Lookup(title,force,state.MetadataLinks.GetValueOrDefault(title.Id),ct);ShowMeta(item);}
            catch(OperationCanceledException){}finally{if(Active(id,ct)&&!refresh.IsDisposed)refresh.Enabled=true;}
        }
        refresh.Click+=async(_,_)=>await Reload(true);
        manual.Click+=async(_,_)=>{
            if(metadata==null||!metadata.Enabled){MessageBox.Show(this,"Ative o TMDB nas configurações.");return;}
            string? value=Ask("Vínculo TMDB","Informe o ID numérico da obra correspondente. Digite 0 para remover a associação.",false);
            if(!int.TryParse(value,out int provider)||provider<0)return;
            if(provider==0){
                if(MessageBox.Show(this,"Remover a associação manual e restaurar busca automática?","TMDB",MessageBoxButtons.YesNo)==DialogResult.Yes){state.MetadataLinks.Remove(title.Id);metadata.Invalidate(title.Id);SaveState();var old=poster.Image;poster.Image=null;old?.Dispose();await Reload(true);}
                return;
            }
            refresh.Enabled=false;manual.Enabled=false;
            try
            {
                var label=await metadata.Probe(title,provider,ct);
                if(!Active(id,ct))return;
                if(label!=null&&MessageBox.Show(this,$"Associar este título a “{label}” (TMDB {provider})?", "Confirmar identidade",MessageBoxButtons.YesNo)==DialogResult.Yes)
                {
                    state.MetadataLinks[title.Id]=provider;metadata.Invalidate(title.Id);SaveState();
                    var previous=poster.Image;poster.Image=null;previous?.Dispose();
                    await Reload(true);
                }
                else if(label==null)MessageBox.Show(this,"O ID não foi confirmado. O vínculo anterior permanece.");

            }
            catch(OperationCanceledException){}finally{if(Active(id,ct)){manual.Enabled=true;refresh.Enabled=true;}}
        };
        var listLabel=Theme.Label(title.Seasons>0?"Temporadas e episódios":"Fontes disponíveis",15,true);view.Controls.Add(listLabel);
        var selector=new ComboBox{Width=Math.Min(730,Math.Max(650,body.Width-80)),DropDownStyle=ComboBoxStyle.DropDownList,BackColor=Theme.Panel,ForeColor=Theme.Text};
        view.Controls.Add(selector);var play=Theme.Button("▶ Assistir",true);play.Enabled=false;view.Controls.Add(play);
        var resume=Theme.Button("Continuar assistindo");resume.Visible=false;view.Controls.Add(resume);
        try
        {
            var rows=await Task.Run(()=>catalog.Sources(title.Id),ct);if(!Active(id,ct))return;
            rows=rows.Where(x=>Catalog.AllowedUrl(x.Url)).ToList();
            foreach(var row in rows)selector.Items.Add((row.Season>0?$"T{row.Season:00} E{row.Episode:00} · ":"")+row.Name);
            if(rows.Count>0){selector.SelectedIndex=0;play.Enabled=true;}
            else{listLabel.Text="Nenhuma fonte compatível cadastrada.";}
            play.Click+=(_,_)=>{if(selector.SelectedIndex>=0)OpenPlayer(title,rows,selector.SelectedIndex);};
            if(state.Recent.TryGetValue(title.Id,out var saved))
            {
                int ix=rows.FindIndex(x=>x.Id==saved.SourceId);if(ix>=0){resume.Visible=true;resume.Click+=(_,_)=>OpenPlayer(title,rows,ix);}
            }
            var cached=metadata?.Cached(title.Id,state.MetadataLinks.GetValueOrDefault(title.Id));if(cached!=null)ShowMeta(cached);
            await Reload(false);
        }catch(OperationCanceledException){}catch{if(Active(id,ct))description.Text="Detalhes indisponíveis. Volte e tente novamente.";}
    }
    void OpenPlayer(TitleRow title,List<SourceRow> rows,int index,bool local=false)
    {
        try{using var player=new PlayerForm(title,rows,index,state,SaveState,local);player.ShowDialog(this);SaveState();}
        catch{MessageBox.Show(this,"Motor de vídeo indisponível. Extraia todos os arquivos do pacote e tente novamente.");}
    }
    void PlayLocal()
    {
        using var f=new OpenFileDialog{Title="Abrir vídeo próprio ou autorizado",Filter="Vídeos|*.mp4;*.mkv;*.webm;*.avi;*.mov;*.ts;*.mpeg;*.mpg|Todos os arquivos|*.*",CheckFileExists=true};
        if(f.ShowDialog(this)==DialogResult.OK)OpenPlayer(new(0,"Local","",Path.GetFileNameWithoutExtension(f.FileName),0,0),new(){new(0,0,Path.GetFileName(f.FileName),0,0,f.FileName)},0,true);
    }
    async void ChooseImport()
    {
        using var f=new OpenFileDialog{Title="Importar catálogo autorizado",Filter="Catálogo UltraCine (*.ucatalog)|*.ucatalog|ZIP (*.zip)|*.zip",CheckFileExists=true};
        if(f.ShowDialog(this)==DialogResult.OK)await ImportCatalog(f.FileName,true);
    }
    async Task ImportCatalog(string archive,bool ask)
    {
        if(ask&&catalog.Ready&&MessageBox.Show(this,"Substituir o catálogo ativo? Favoritos e informações do catálogo anterior ficam preservados no perfil local.","Importar catálogo",MessageBoxButtons.YesNo)!=DialogResult.Yes)return;
        request?.Cancel();SaveState();Enabled=false;summary.Text="Validando catálogo...";
        try{await Task.Run(()=>catalog.Import(archive));LoadCatalogState();page=0;category="Início";}
        catch{MessageBox.Show(this,"Catálogo inválido ou indisponível. O anterior permanece preservado.");}
        finally{if(!closing){Enabled=true;ShowCatalog();}}
    }
    string? Ask(string title,string label,bool secret)
    {
        using var form=new Form{Text=title,Size=new Size(560,185),StartPosition=FormStartPosition.CenterParent,BackColor=Theme.Surface,ForeColor=Theme.Text};
        var help=Theme.Label(label,11);help.MaximumSize=new Size(515,0);help.Dock=DockStyle.Top;
        var input=new TextBox{Dock=DockStyle.Top,UseSystemPasswordChar=secret,BackColor=Theme.Panel,ForeColor=Theme.Text};var ok=Theme.Button("Confirmar",true);ok.Dock=DockStyle.Bottom;ok.DialogResult=DialogResult.OK;form.AcceptButton=ok;
        form.Controls.Add(input);form.Controls.Add(help);form.Controls.Add(ok);
        return form.ShowDialog(this)==DialogResult.OK?input.Text.Trim():null;
    }
    async Task ShowCoverage(Form owner)
    {
        var service=metadata;if(service==null)return;
        var links=new Dictionary<long,int>(state.MetadataLinks);
        using var dialog=new Form{Text="Diagnóstico de metadados · UltraCine",Size=new Size(900,490),StartPosition=FormStartPosition.CenterParent,BackColor=Theme.Surface,ForeColor=Theme.Text};
        var headline=Theme.Label("Verificando o catálogo e as capas já baixadas...",15,true);headline.Dock=DockStyle.Top;headline.Padding=new Padding(12);
        var notes=Theme.Label("Esta auditoria é local: não faz buscas em massa nem transmite URLs ou credenciais. Pendentes serão consultados ao navegar pelo catálogo.",10);notes.Dock=DockStyle.Bottom;notes.MaximumSize=new Size(840,0);notes.Padding=new Padding(12);
        var grid=new DataGridView{Dock=DockStyle.Fill,ReadOnly=true,AllowUserToAddRows=false,AllowUserToDeleteRows=false,AutoSizeColumnsMode=DataGridViewAutoSizeColumnsMode.DisplayedCells,BackgroundColor=Theme.Panel,RowHeadersVisible=false};
        var export=Theme.Button("Salvar relatório de cobertura (JSON)",true);export.Dock=DockStyle.Bottom;export.Enabled=false;
        dialog.Controls.Add(grid);dialog.Controls.Add(notes);dialog.Controls.Add(export);dialog.Controls.Add(headline);
        List<CoverageRow>? rows=null;
        dialog.Shown+=async(_,_)=>{
            try
            {
                rows=await Task.Run(()=>service.Coverage(catalog.AllTitles(),links));
                if(dialog.IsDisposed)return;
                headline.Text=$"{rows.Sum(x=>x.Total):N0} títulos verificados · {rows.Sum(x=>x.Covers):N0} capas válidas no cache · {rows.Sum(x=>x.Pending):N0} pendentes";
                foreach(string column in new[]{"Categoria","Total","Elegíveis","Vinculados","Capas válidas","Sinopses","Parciais","Sem correspondência","Pendentes","Capas danificadas"})grid.Columns.Add(column,column);
                foreach(var x in rows)grid.Rows.Add(x.Category,x.Total,x.Eligible,x.Matched,x.Covers,x.Synopses,x.Partial,x.Unresolved,x.Pending,x.DamagedCovers);
                export.Enabled=true;
            }
            catch{if(!dialog.IsDisposed)headline.Text="Não foi possível verificar o cache local.";}
        };
        export.Click+=(_,_)=>{
            if(rows==null)return;
            using var file=new SaveFileDialog{FileName="UltraCine-Cobertura-TMDB.json",Filter="Relatório JSON|*.json"};
            if(file.ShowDialog(dialog)==DialogResult.OK)try{
                File.WriteAllText(file.FileName,System.Text.Json.JsonSerializer.Serialize(new{version="1.0-QA2",generatedUtc=DateTime.UtcNow,credentialPresent=service.Enabled,categories=rows},new System.Text.Json.JsonSerializerOptions{WriteIndented=true}));MessageBox.Show(dialog,"Relatório salvo, sem token, nomes de títulos ou URLs.");
            }catch{MessageBox.Show(dialog,"Não foi possível salvar o relatório.");}
        };
        dialog.ShowDialog(owner);
        await Task.CompletedTask;
    }
    void Settings()
    {
        request?.Cancel();debounce.Stop();
        using var form=new Form{Text="Configurações · UltraCine",Size=new Size(660,530),StartPosition=FormStartPosition.CenterParent,BackColor=Theme.Surface,ForeColor=Theme.Text};
        var p=new FlowLayoutPanel{Dock=DockStyle.Fill,WrapContents=false,FlowDirection=FlowDirection.TopDown,AutoScroll=true,Padding=new Padding(18)};
        var intro=Theme.Label("Biblioteca e metadados",19,true);p.Controls.Add(intro);
        var status=Theme.Label("TMDB: "+(token.Read()!=null?"credencial protegida no Windows":"não ativado"),11);p.Controls.Add(status);
        var import=Theme.Button("Importar catálogo");import.Click+=(_,_)=>{form.Close();ChooseImport();};p.Controls.Add(import);
        var tmdb=Theme.Button("Validar e ativar TMDB");tmdb.Click+=async(_,_)=>{string? candidate=Ask("Credencial TMDB","Cole seu token de leitura (não compartilhe no chat).",true);if(candidate==null)return;
            tmdb.Enabled=false;try{using var temporary=metadata==null?new Metadata(token,Path.Combine(root,"validation-cache")):null;var service=metadata??temporary!;using var cts=new CancellationTokenSource(TimeSpan.FromSeconds(25));bool valid=await service.Activate(candidate,cts.Token);if(valid)metadata?.ResetSession();if(!form.IsDisposed)status.Text=valid?"TMDB: credencial validada e protegida.":"Credencial inválida; anterior preservada.";}catch{status.Text="Não foi possível validar; credencial anterior preservada.";}finally{if(!form.IsDisposed)tmdb.Enabled=true;}};
        p.Controls.Add(tmdb);
        var validate=Theme.Button("Testar conexão TMDB existente");validate.Click+=async(_,_)=>{
            if(metadata?.Enabled!=true){status.Text="TMDB: não ativado";return;}
            validate.Enabled=false;status.Text="TMDB: testando...";
            try{using var cts=new CancellationTokenSource(TimeSpan.FromSeconds(25));bool ok=await metadata!.ValidateExisting(cts.Token);if(!form.IsDisposed)status.Text=ok?"TMDB: conexão real validada.":"TMDB: resposta inválida.";}
            catch{if(!form.IsDisposed)status.Text="TMDB: não foi possível validar; confira a conexão e a credencial.";}
            finally{if(!form.IsDisposed)validate.Enabled=true;}
        };p.Controls.Add(validate);
        var audit=Theme.Button("Verificar todas as capas e informações (cache local)");audit.Click+=async(_,_)=>{
            if(metadata==null||!catalog.Ready){MessageBox.Show(form,"Importe o catálogo primeiro.");return;}
            audit.Enabled=false;
            try{await ShowCoverage(form);}
            catch{if(!form.IsDisposed)MessageBox.Show(form,"Não foi possível gerar o relatório local.");}
            finally{if(!form.IsDisposed)audit.Enabled=true;}
        };p.Controls.Add(audit);
        var clear=Theme.Button("Desativar TMDB");clear.Click+=(_,_)=>{token.Clear();metadata?.ResetSession();status.Text="TMDB: desativado";};p.Controls.Add(clear);
        var url=Theme.Button("Abrir painel TMDB");url.Click+=(_,_)=>{try{Process.Start(new ProcessStartInfo("https://www.themoviedb.org/settings/api"){UseShellExecute=true});}catch{}};p.Controls.Add(url);
        var logoPath=Path.Combine(AppContext.BaseDirectory,"tmdb-credit.png");
        if(File.Exists(logoPath))
        {
            var logo=new PictureBox{Width=145,Height=45,SizeMode=PictureBoxSizeMode.Zoom,BackColor=Theme.Surface};
            if(SetImage(logo,logoPath)){logo.Disposed+=(_,_)=>logo.Image?.Dispose();p.Controls.Add(logo);}else logo.Dispose();
        }
        var attribution=Theme.Label("Sobre / Créditos\nDados e imagens: The Movie Database (TMDB).\nThis product uses the TMDB API but is not endorsed or certified by TMDB.\nPlayer: LibVLC / LibVLCSharp.",10);attribution.ForeColor=Theme.Muted;attribution.MaximumSize=new Size(520,0);p.Controls.Add(attribution);
        form.Controls.Add(p);form.ShowDialog(this);ShowCatalog();
    }
}
