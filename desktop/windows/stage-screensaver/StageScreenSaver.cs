using System;
using System.ComponentModel;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows.Forms;
using Microsoft.Win32.SafeHandles;

internal static class StageScreenSaver
{
    private const string StageApplication = "EchoMusicStage";
    private const string SaverArgument = "--echo-stage-screen-saver";

    [STAThread]
    private static int Main(string[] args)
    {
        string mode;
        IntPtr parent;
        if (!TryReadRequest(args, out mode, out parent))
            return 2;

        try
        {
            if (mode == "s")
                return RunStage();
            if (mode == "c")
            {
                var owner = Native.IsWindow(parent) ? new WindowOwner(parent) : null;
                MessageBox.Show(owner, "Open EchoMusicStage.exe and use Settings → Stage screensaver. " +
                    "Keep EchoMusicStage.scr beside EchoMusicStage.exe and the app and runtime folders.",
                    "Echo Stage screen saver", MessageBoxButtons.OK, MessageBoxIcon.Information);
            }
            else if (Native.IsWindow(parent))
            {
                using (var preview = new Preview(parent))
                    Application.Run(preview);
            }
            return 0;
        }
        catch (Exception error)
        {
            if (mode == "s")
                MessageBox.Show(error.Message, "Echo Stage screen saver", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }
    }

    internal static bool TryReadRequest(string[] args, out string mode, out IntPtr parent)
    {
        mode = "c";
        parent = IntPtr.Zero;
        if (args.Length == 0)
            return true;
        if (args.Length > 2 || args[0].Length < 2 || (args[0][0] != '/' && args[0][0] != '-'))
            return false;
        var command = args[0].Substring(1).Split(new[] { ':' }, 2);
        mode = command[0].ToLowerInvariant();
        if (mode == "s")
            return args.Length == 1 && command.Length == 1;
        if (mode != "p" && mode != "c")
            return false;
        if (command.Length == 2 && args.Length == 2)
            return false;
        string handle = command.Length == 2 ? command[1] : args.Length == 2 ? args[1] : null;
        long value;
        if (handle == null)
            return mode == "c";
        if (!long.TryParse(handle, NumberStyles.None, CultureInfo.InvariantCulture, out value) || value <= 0 ||
            (IntPtr.Size == 4 && value > uint.MaxValue))
            return false;
        parent = IntPtr.Size == 4 ? new IntPtr(unchecked((int)value)) : new IntPtr(value);
        return true;
    }

    private static int RunStage()
    {
        string directory = AppDomain.CurrentDomain.BaseDirectory;
        string launcher = Path.Combine(directory, StageApplication + ".exe");
        string configuration = Path.Combine(directory, "app", StageApplication + ".cfg");
        bool isStage = false;
        if (File.Exists(configuration))
            foreach (string line in File.ReadLines(configuration))
                isStage |= line == "java-options=-Decho.staging=true";
        if (!File.Exists(launcher) || !isStage)
            throw new InvalidOperationException("Keep EchoMusicStage.scr with the built Echo Stage app image.");

        var start = new ProcessStartInfo(launcher, SaverArgument) { WorkingDirectory = directory, UseShellExecute = false };
        start.EnvironmentVariables.Remove("_JAVA_OPTIONS");
        start.EnvironmentVariables.Remove("JAVA_TOOL_OPTIONS");
        start.EnvironmentVariables.Remove("JDK_JAVA_OPTIONS");

        // This job owns only the new handoff process. An existing Stage player stays outside it.
        using (SafeFileHandle job = Native.CreateJobObject(IntPtr.Zero, null))
        {
            if (job.IsInvalid)
                throw new Win32Exception();
            var limits = new Native.JobLimits();
            limits.Basic.LimitFlags = Native.KillOnJobClose;
            if (!Native.SetInformationJobObject(job, Native.ExtendedLimitInformation, ref limits, (uint)Marshal.SizeOf(limits)))
                throw new Win32Exception();
            using (Process process = Process.Start(start))
            {
                if (!Native.AssignProcessToJobObject(job, process.Handle))
                {
                    int nativeError = Marshal.GetLastWin32Error();
                    if (!process.HasExited)
                    {
                        try { process.Kill(); } catch (InvalidOperationException) {}
                        throw new Win32Exception(nativeError);
                    }
                }
                process.WaitForExit();
                return process.ExitCode;
            }
        }
    }

    private sealed class WindowOwner : IWin32Window
    {
        internal WindowOwner(IntPtr handle) { Handle = handle; }
        public IntPtr Handle { get; private set; }
    }

    private sealed class Preview : Form
    {
        private readonly IntPtr parent;
        private readonly uint parentProcess;
        private readonly Timer resize = new Timer { Interval = 250 };

        internal Preview(IntPtr parent)
        {
            this.parent = parent;
            Native.GetWindowThreadProcessId(parent, out parentProcess);
            FormBorderStyle = FormBorderStyle.None;
            ShowInTaskbar = false;
            TopLevel = false;
            DoubleBuffered = true;
            resize.Tick += delegate { FitParent(); };
            FitParent();
            resize.Start();
        }

        protected override CreateParams CreateParams
        {
            get
            {
                var parameters = base.CreateParams;
                parameters.Parent = parent;
                parameters.Style = (parameters.Style & ~Native.PopupStyle) | Native.ChildStyle;
                return parameters;
            }
        }

        private void FitParent()
        {
            uint process;
            Native.Rectangle rect;
            if (Native.GetWindowThreadProcessId(parent, out process) == 0 || process != parentProcess ||
                !Native.GetClientRect(parent, out rect))
            {
                Close();
                return;
            }
            Bounds = new Rectangle(0, 0, rect.Right, rect.Bottom);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            base.OnPaint(e);
            if (ClientSize.Width <= 0 || ClientSize.Height <= 0)
                return;
            using (var background = new LinearGradientBrush(ClientRectangle, Color.FromArgb(14, 27, 49),
                Color.FromArgb(58, 32, 85), 35f))
            using (var title = new Font(Font.FontFamily, Math.Max(6, ClientSize.Height / 8f), FontStyle.Bold,
                GraphicsUnit.Pixel))
            {
                e.Graphics.FillRectangle(background, ClientRectangle);
                TextRenderer.DrawText(e.Graphics, "Echo Stage", title, ClientRectangle, Color.White,
                    TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPrefix);
            }
        }

        protected override void Dispose(bool disposing)
        {
            if (disposing)
                resize.Dispose();
            base.Dispose(disposing);
        }
    }

    private static class Native
    {
        internal const int ChildStyle = 0x40000000;
        internal const int PopupStyle = unchecked((int)0x80000000);
        internal const int ExtendedLimitInformation = 9;
        internal const uint KillOnJobClose = 0x00002000;

        [StructLayout(LayoutKind.Sequential)]
        internal struct Rectangle { internal int Left, Top, Right, Bottom; }

        [StructLayout(LayoutKind.Sequential)]
        internal struct BasicJobLimits
        {
            internal long PerProcessTime, PerJobTime;
            internal uint LimitFlags;
            internal UIntPtr MinimumWorkingSet, MaximumWorkingSet;
            internal uint ActiveProcessLimit;
            internal UIntPtr Affinity;
            internal uint PriorityClass, SchedulingClass;
        }

        [StructLayout(LayoutKind.Sequential)]
        internal struct JobLimits
        {
            internal BasicJobLimits Basic;
            internal ulong ReadOperations, WriteOperations, OtherOperations, ReadBytes, WriteBytes, OtherBytes;
            internal UIntPtr ProcessMemoryLimit, JobMemoryLimit, PeakProcessMemory, PeakJobMemory;
        }

        [DllImport("user32.dll")]
        internal static extern bool IsWindow(IntPtr handle);

        [DllImport("user32.dll")]
        internal static extern bool GetClientRect(IntPtr handle, out Rectangle rect);

        [DllImport("user32.dll")]
        internal static extern uint GetWindowThreadProcessId(IntPtr handle, out uint processId);

        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        internal static extern SafeFileHandle CreateJobObject(IntPtr attributes, string name);

        [DllImport("kernel32.dll", SetLastError = true)]
        internal static extern bool SetInformationJobObject(SafeFileHandle job, int informationClass,
            ref JobLimits limits, uint length);

        [DllImport("kernel32.dll", SetLastError = true)]
        internal static extern bool AssignProcessToJobObject(SafeFileHandle job, IntPtr process);
    }
}
