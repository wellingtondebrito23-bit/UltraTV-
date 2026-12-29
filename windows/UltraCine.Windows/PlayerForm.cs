using LibVLCSharp.Shared;
using LibVLCSharp.WinForms;
namespace UltraCine.Windows;

internal sealed class PlayerForm : Form
{
    readonly LibVLC core;
    readonly MediaPlayer player;
    readonly VideoView view;
    readonly TitleRow title;
    readonly List<SourceRow> sources;
    readonly UserState state;
    readonly Action save;
    readonly bool local;
    readonly System.Windows.Forms.Timer tick=new(){Interval=500};
    readonly TrackBar progress=new(){Minimum=0,Maximum=1000,TickStyle=TickStyle.None,Dock=DockStyle.Fill};
    readonly Label position=new(){AutoSize=true,ForeColor=Theme.Muted,Padding=new(8,8,8,0)};
    readonly Label status=new(){AutoSize=true,ForeColor=Theme.Muted,Padding=new(8,10,6,0)};
    readonly Button pause=Theme.Button("Pausar"),skip=Theme.Button("Pular abertura"),next=Theme.Button("Próximo episódio"),reconnect=Theme.Button("Reconectar");
    readonly CheckBox autoNext=new(){Text="Próximo automático",Checked=true,AutoSize=true,ForeColor=Theme.Text,Padding=new(5,9,0,0)};
    readonly Panel bars=new(){Dock=DockStyle.Bottom,Height=111,BackColor=Theme.Surface};
    Media? media;int index;bool dragging,closing,openingSkipped,fullscreen,starting,httpApproved,ended;
    long resume=-1,lastSave,lastGood;
    public PlayerForm(TitleRow title,List<SourceRow> sources,int index,UserState state,Action save,bool local=false)
    {
        this.title=title;this.sources=sources;this.index=index;this.state=state;this.save=save;this.local=local;
        Text="UltraCine · "+title.Name;BackColor=Color.Black;ForeColor=Theme.Text;StartPosition=FormStartPosition.CenterParent;
        MinimumSize=new Size(840,540);Size=new Size(1200,740);KeyPreview=true;
        Core.Initialize();core=new LibVLC("--no-video-title-show","--network-caching=1800","--file-caching=500","--quiet");
        player=new MediaPlayer(core);view=new VideoView{Dock=DockStyle.Fill,BackColor=Color.Black,MediaPlayer=player};
        Controls.Add(view);Controls.Add(bars);
        var row=new FlowLayoutPanel{Dock=DockStyle.Top,Height=63,Padding=new Padding(6),WrapContents=false,AutoScroll=true,BackColor=Theme.Surface};
        var timeRow=new TableLayoutPanel{Dock=DockStyle.Bottom,Height=40,ColumnCount=2};timeRow.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,100));timeRow.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));timeRow.Controls.Add(progress,0,0);timeRow.Controls.Add(position,1,0);
        bars.Controls.Add(row);bars.Controls.Add(timeRow);
        void button(string text,Action action){var b=Theme.Button(text);b.Click+=(_,_)=>action();row.Controls.Add(b);}
        button("Voltar",Close);pause.Click+=(_,_)=>TogglePause();row.Controls.Add(pause);
        button("−10 s",()=>Seek(-10000));button("+10 s",()=>Seek(10000));next.Click+=(_,_)=>Next();row.Controls.Add(next);
        skip.Click+=(_,_)=>Skip();row.Controls.Add(skip);button("Abertura",ConfigureOpening);button("Áudio",()=>Tracks(false));button("Legendas",()=>Tracks(true));
        var volume=new TrackBar{Minimum=0,Maximum=100,Value=Math.Clamp(state.Volume,0,100),Width=100,TickStyle=TickStyle.None,Height=36,AccessibleName="Volume"};
        volume.ValueChanged+=(_,_)=>{player.Volume=volume.Value;state.Volume=volume.Value;};row.Controls.Add(volume);
        var rate=new ComboBox{DropDownStyle=ComboBoxStyle.DropDownList,Width=75,BackColor=Theme.Panel,ForeColor=Theme.Text};rate.Items.AddRange(new object[]{"0,75×","1×","1,25×","1,5×","2×"});rate.SelectedIndex=1;
        rate.SelectedIndexChanged+=(_,_)=>{if(rate.SelectedIndex>=0)player.SetRate(new[]{.75f,1f,1.25f,1.5f,2f}[rate.SelectedIndex]);};row.Controls.Add(rate);
        button("Tela cheia",ToggleFull);reconnect.Click+=(_,_)=>{if(!starting){long current=player.Time;Start(current>0?current:lastGood);}};row.Controls.Add(reconnect);row.Controls.Add(autoNext);row.Controls.Add(status);
        progress.MouseDown+=(_,_)=>dragging=true;progress.MouseUp+=(_,_)=>{dragging=false;if(player.IsSeekable&&player.Length>0)player.Position=progress.Value/1000f;};progress.KeyUp+=(_,_)=>{if(player.IsSeekable&&player.Length>0)player.Position=progress.Value/1000f;};
        player.Playing+=(_,_)=>UI(()=>{starting=false;status.Text="Reproduzindo";pause.Text="Pausar";player.Volume=Math.Clamp(state.Volume,0,100);});
        player.Paused+=(_,_)=>UI(()=>{status.Text="Pausado";pause.Text="Reproduzir";});
        player.EncounteredError+=(_,_)=>UI(()=>{starting=false;status.Text="Falha na reprodução. Tente reconectar ou outra fonte.";});
        player.EndReached+=(_,_)=>UI(()=>{if(ended)return;ended=true;starting=false;SaveProgress();status.Text="Reprodução concluída.";if(autoNext.Checked&&FindNext()>=0)Next();});
        tick.Tick+=(_,_)=>UpdatePlayer();
        Shown+=(_,_)=>{Start(InitialResume());tick.Start();};
        FormClosing+=(_,_)=>{closing=true;tick.Stop();SaveProgress();try{player.Stop();}catch{}};
        FormClosed+=(_,_)=>{tick.Dispose();view.MediaPlayer=null;media?.Dispose();player.Dispose();core.Dispose();};
        KeyDown+=(_,e)=>{if(e.KeyCode==Keys.F11){ToggleFull();e.Handled=true;}else if(e.KeyCode==Keys.Escape&&fullscreen){ToggleFull();e.Handled=true;}};
    }
    long InitialResume()=>!local&&state.Recent.TryGetValue(title.Id,out var r)&&r.SourceId==sources[index].Id?r.Position:0;
    void UI(Action action){if(closing||IsDisposed)return;try{BeginInvoke(new Action(()=>{if(!closing&&!IsDisposed)action();}));}catch(InvalidOperationException){}}
    void Start(long at)
    {
        var item=sources[index];if(!local&&!Catalog.AllowedUrl(item.Url)){status.Text="Fonte inválida ou não permitida.";starting=false;return;}
        if(!local&&item.Url.StartsWith("http://",StringComparison.OrdinalIgnoreCase)&&!httpApproved)
        {
            if(MessageBox.Show(this,"Esta fonte usa HTTP sem criptografia. Prossiga somente se você conhece a origem e possui autorização para assistir.","Fonte sem HTTPS",MessageBoxButtons.YesNo,MessageBoxIcon.Warning)!=DialogResult.Yes){status.Text="Reprodução cancelada.";return;}
            httpApproved=true;
        }
        try
        {
            starting=true;ended=false;openingSkipped=false;resume=Math.Max(0,at);lastGood=resume;
            status.Text="Abrindo vídeo…";player.Stop();media?.Dispose();
            media=new Media(core,item.Url,local?FromType.FromPath:FromType.FromLocation);
            media.AddOption(":no-video-title-show");if(!player.Play(media)){starting=false;status.Text="Não foi possível iniciar esta fonte.";}
            Text="UltraCine · "+title.Name+(!local&&item.Season>0?$" · T{item.Season:00} E{item.Episode:00}":"");
        }
        catch{starting=false;status.Text="Fonte indisponível ou formato incompatível.";}
    }
    void TogglePause(){if(player.IsPlaying)player.Pause();else if(!starting)player.Play();}
    void Seek(long delta){if(player.IsSeekable&&player.Length>0)player.Time=Math.Clamp(player.Time+delta,0,Math.Max(0,player.Length-500));}
    void UpdatePlayer()
    {
        if(closing)return;
        long duration=player.Length,t=player.Time;
        if(t>=0&&player.IsPlaying)lastGood=t;
        if(resume>0&&player.IsSeekable&&duration>0&&player.IsPlaying){player.Time=Math.Min(resume,Math.Max(0,duration-1000));resume=-1;}
        if(!dragging&&duration>0&&t>=0)progress.Value=(int)Math.Clamp(t*1000/duration,0,1000);
        position.Text=$"{Clock(Math.Max(0,t))} / {Clock(Math.Max(0,duration))}";
        progress.Enabled=player.IsSeekable&&duration>0;next.Enabled=FindNext()>=0;
        skip.Enabled=CanSkip(t,duration);
        if(skip.Enabled&&state.Openings.TryGetValue(title.Id,out var intro)&&intro.Auto&&!openingSkipped)Skip();
        if(Environment.TickCount64-lastSave>=10000){lastSave=Environment.TickCount64;SaveProgress();}
    }
    static string Clock(long ms)=>TimeSpan.FromMilliseconds(ms).ToString(ms>=3600000?@"h\:mm\:ss":@"mm\:ss");
    bool CanSkip(long t,long duration)=>!openingSkipped&&player.IsSeekable&&state.Openings.TryGetValue(title.Id,out var o)&&o.Start>=0&&o.End>o.Start&&o.End<=600&&duration>o.End*1000L&&t>=o.Start*1000L&&t<o.End*1000L;
    void Skip(){if(CanSkip(player.Time,player.Length)){player.Time=state.Openings[title.Id].End*1000L;openingSkipped=true;}}
    void SaveProgress(){if(local)return;try{state.Record(title.Id,sources[index].Id,player.Time,player.Length);save();}catch{}}
    int FindNext()
    {
        if(local||index<0||index>=sources.Count)return -1;var current=sources[index];if(current.Season<=0||current.Episode<=0)return -1;
        return sources.FindIndex(s=>s.Season>current.Season||s.Season==current.Season&&s.Episode>current.Episode);
    }
    void Next(){int n=FindNext();if(n<0)return;SaveProgress();index=n;Start(0);}
    void ToggleFull(){fullscreen=!fullscreen;FormBorderStyle=fullscreen?FormBorderStyle.None:FormBorderStyle.Sizable;WindowState=fullscreen?FormWindowState.Maximized:FormWindowState.Normal;}
    void Tracks(bool subtitles)
    {
        try
        {
            var tracks=(subtitles?player.SpuDescription:player.AudioTrackDescription).Where(x=>subtitles||x.Id>=0).ToArray();
            if(tracks.Length==0){MessageBox.Show(this,"Nenhuma faixa disponível nesta mídia.");return;}
            using var chooser=new Form{Text=subtitles?"Legendas":"Áudio",Size=new Size(420,180),StartPosition=FormStartPosition.CenterParent,BackColor=Theme.Surface,ForeColor=Theme.Text};
            var select=new ComboBox{DropDownStyle=ComboBoxStyle.DropDownList,Dock=DockStyle.Top,BackColor=Theme.Panel,ForeColor=Theme.Text};foreach(var tr in tracks)select.Items.Add(tr.Name??"Faixa "+tr.Id);select.SelectedIndex=0;
            var ok=Theme.Button("Aplicar");ok.Dock=DockStyle.Bottom;ok.Click+=(_,_)=>{if(select.SelectedIndex>=0){int id=tracks[select.SelectedIndex].Id;if(subtitles)player.SetSpu(id);else player.SetAudioTrack(id);}chooser.Close();};
            chooser.Controls.Add(select);chooser.Controls.Add(ok);chooser.ShowDialog(this);
        }catch{MessageBox.Show(this,"Faixas ainda não disponíveis.");}
    }
    void ConfigureOpening()
    {
        if(local)return;
        var current=state.Openings.TryGetValue(title.Id,out var saved)?saved:new Opening(0,90,false);
        using var d=new Form{Text="Intervalo da abertura (segundos)",Size=new Size(365,245),StartPosition=FormStartPosition.CenterParent,BackColor=Theme.Surface,ForeColor=Theme.Text};
        var panel=new FlowLayoutPanel{Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,Padding=new Padding(16),WrapContents=false};
        var start=new NumericUpDown{Minimum=0,Maximum=599,Value=Math.Clamp(current.Start,0,599)};var end=new NumericUpDown{Minimum=1,Maximum=600,Value=Math.Clamp(current.End,1,600)};
        var auto=new CheckBox{Text="Pular automaticamente",AutoSize=true,Checked=current.Auto,ForeColor=Theme.Text};var ok=Theme.Button("Salvar");
        panel.Controls.Add(new Label{Text="Início",AutoSize=true});panel.Controls.Add(start);panel.Controls.Add(new Label{Text="Fim",AutoSize=true});panel.Controls.Add(end);panel.Controls.Add(auto);panel.Controls.Add(ok);
        ok.Click+=(_,_)=>{if(end.Value<=start.Value){MessageBox.Show(d,"O fim deve ser maior que o início.");return;}state.Openings[title.Id]=new((int)start.Value,(int)end.Value,auto.Checked);openingSkipped=false;save();d.Close();};d.Controls.Add(panel);d.ShowDialog(this);
    }
}
