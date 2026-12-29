using LibVLCSharp.Shared;
namespace UltraCine.Windows;
internal static class Program
{
    [STAThread]
    static void Main(string[] args)
    {
        if (args.Length == 4 && args[0] == "--self-test")
        {
            Environment.ExitCode = SelfTest.Run(args[1],args[2],args[3]);
            return;
        }
        ApplicationConfiguration.Initialize();
        try
        {
            using var form = new MainForm();
            Application.Run(form);
        }
        catch
        {
            MessageBox.Show("Não foi possível iniciar o UltraCine. Verifique se todos os arquivos do pacote foram extraídos.","UltraCine",MessageBoxButtons.OK,MessageBoxIcon.Error);
        }
    }
}
