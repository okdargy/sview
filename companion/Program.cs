using System.ComponentModel;
using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json.Nodes;
using Microsoft.Win32;

const int Port = 8975;
var listener = new TcpListener(IPAddress.Loopback, Port);
try { listener.Start(); }
catch (SocketException)
{
    MessageBox.Show($"Port {Port} is in use. Is sview companion already running?", "sview companion");
    return;
}

var settings = Registry.CurrentUser.CreateSubKey(@"Software\sview-companion");
var run = Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run");
var serial = settings.GetValue("Serial") as string;
SetStartOnBoot((int)settings.GetValue("StartOnBoot", 1) == 1);

var gate = new SemaphoreSlim(1, 1);
var clients = new List<TcpClient>();
GlobalSystemMediaTransportControlsSession? session = null;
byte[]? artBytes = null;
int pending = 0, pendingArt = 0;
NotifyIcon? tray = null;
Icon connected = Dot(Color.FromArgb(30, 215, 96)), idle = Dot(Color.Gray);
SynchronizationContext? ui = null;

var trayThread = new Thread(() =>
{
    SynchronizationContext.SetSynchronizationContext(ui = new WindowsFormsSynchronizationContext());
    var devices = new ToolStripMenuItem("Device");
    var menu = new ContextMenuStrip { Items = {
        devices,
        new ToolStripMenuItem("Reconnect Echo (adb reverse)", null, (_, _) => Task.Run(RunAdbReverse)),
        new ToolStripSeparator(),
        new ToolStripMenuItem("Start on boot", null, (s, _) => SetStartOnBoot(((ToolStripMenuItem)s!).Checked))
            { CheckOnClick = true, Checked = run.GetValue("sview-companion") != null },
        new ToolStripMenuItem("Exit", null, (_, _) => { tray!.Visible = false; Environment.Exit(0); }),
    } };
    menu.Opening += (_, _) => FillDevices(devices);
    tray = new NotifyIcon { Icon = idle, Text = "sview companion", Visible = true, ContextMenuStrip = menu };
    Task.Run(RunAdbReverse);
    Application.Run();
}) { IsBackground = true };
trayThread.SetApartmentState(ApartmentState.STA);
trayThread.Start();

var manager = await GlobalSystemMediaTransportControlsSessionManager.RequestAsync();
manager.CurrentSessionChanged += (_, _) => _ = Rebind();
manager.SessionsChanged += (_, _) => _ = Rebind();
await Rebind();
using var timer = new System.Threading.Timer(_ => Schedule(false), null, 5000, 5000);

while (true)
{
    var tcp = await listener.AcceptTcpClientAsync();
    tcp.NoDelay = true;
    tcp.SendTimeout = 2000;
    await gate.WaitAsync();
    clients.Add(tcp);
    artBytes = null;
    gate.Release();
    Schedule(true);
}

async Task Rebind()
{
    await gate.WaitAsync();
    try
    {
        var next = manager.GetSessions().FirstOrDefault(s => s.SourceAppUserModelId.Contains("Spotify", StringComparison.OrdinalIgnoreCase))
                   ?? manager.GetCurrentSession();
        if (next == session) return;
        session = next;
        if (next != null)
        {
            next.MediaPropertiesChanged += (_, _) => { if (next == session) Schedule(true); };
            next.PlaybackInfoChanged += (_, _) => { if (next == session) Schedule(false); };
            next.TimelinePropertiesChanged += (_, _) => { if (next == session) Schedule(false); };
        }
    }
    catch { }
    finally { gate.Release(); }
    Schedule(true);
}

void Schedule(bool readArt)
{
    if (readArt) Interlocked.Exchange(ref pendingArt, 1);
    if (Interlocked.Exchange(ref pending, 1) == 1) return;
    _ = Task.Run(async () =>
    {
        await Task.Delay(150);
        Interlocked.Exchange(ref pending, 0);
        await Publish(Interlocked.Exchange(ref pendingArt, 0) == 1);
    });
}

async Task Publish(bool readArt)
{
    await gate.WaitAsync();
    try
    {
        var msg = await Snapshot(readArt);
        Send(msg);
        var text = $"sview companion\n{(msg["title"] == null ? "nothing playing" : $"{msg["title"]} - {msg["artist"]}")}\n{clients.Count} client(s)";
        var icon = clients.Count > 0 ? connected : idle;
        ui?.Post(_ => { tray!.Text = text.Length > 127 ? text[..127] : text; tray.Icon = icon; }, null);
    }
    catch { }
    finally { gate.Release(); }
}

async Task<JsonObject> Snapshot(bool readArt)
{
    var s = session;
    var props = s == null ? null : await s.TryGetMediaPropertiesAsync();
    var t = s?.GetTimelineProperties();
    var playing = s?.GetPlaybackInfo()?.PlaybackStatus == GlobalSystemMediaTransportControlsSessionPlaybackStatus.Playing;
    long duration = t == null ? 0 : (long)(t.EndTime - t.StartTime).TotalMilliseconds;
    long position = t == null ? 0 : (long)t.Position.TotalMilliseconds;
    if (t != null && playing && t.LastUpdatedTime.Year > 2000)
        position += (long)Math.Max(0, (DateTimeOffset.Now - t.LastUpdatedTime).TotalMilliseconds);
    if (duration > 0) position = Math.Clamp(position, 0, duration);
    var msg = new JsonObject
    {
        ["title"] = NullIfEmpty(props?.Title),
        ["artist"] = NullIfEmpty(props?.Artist),
        ["album"] = NullIfEmpty(props?.AlbumTitle),
        ["durationMs"] = duration,
        ["positionMs"] = position,
        ["playing"] = playing,
    };
    if (!readArt) return msg;
    var bytes = await ReadThumbnail(props?.Thumbnail);
    if (!(bytes ?? []).SequenceEqual(artBytes ?? [])) msg["art"] = (artBytes = bytes) == null ? null : Convert.ToBase64String(bytes!);
    return msg;
}

void Send(JsonObject msg)
{
    var line = Encoding.UTF8.GetBytes(msg.ToJsonString() + "\n");
    foreach (var c in clients.ToList())
    {
        try { c.GetStream().Write(line); }
        catch { clients.Remove(c); c.Dispose(); }
    }
}

void RunAdbReverse()
{
    var (ok, output) = Adb((serial == null ? "" : $"-s {serial} ") + $"reverse tcp:{Port} tcp:{Port}");
    ui?.Post(_ => tray!.ShowBalloonTip(5000, "sview companion", ok ? "Echo connected" : $"adb reverse failed: {output.Trim()}",
        ok ? ToolTipIcon.Info : ToolTipIcon.Warning), null);
}

void FillDevices(ToolStripMenuItem parent)
{
    parent.DropDownItems.Clear();
    foreach (var f in Adb("devices -l").Output.Split('\n')
                 .Select(l => l.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries))
                 .Where(f => f.Length > 1 && f[1] == "device"))
    {
        var model = f.FirstOrDefault(x => x.StartsWith("model:"))?[6..].Split('_', StringSplitOptions.RemoveEmptyEntries) ?? [];
        parent.DropDownItems.Add(new ToolStripMenuItem($"{string.Join(' ', model)} ({f[0]})".Trim(), null,
            (_, _) => { settings.SetValue("Serial", serial = f[0]); Task.Run(RunAdbReverse); }) { Checked = f[0] == serial });
    }
    if (parent.DropDownItems.Count == 0) parent.DropDownItems.Add(new ToolStripMenuItem("No devices found") { Enabled = false });
}

void SetStartOnBoot(bool on)
{
    settings.SetValue("StartOnBoot", on ? 1 : 0);
    if (on) run.SetValue("sview-companion", $"\"{Environment.ProcessPath}\"");
    else run.DeleteValue("sview-companion", false);
}

static (bool Ok, string Output) Adb(string args)
{
    try
    {
        using var p = Process.Start(new ProcessStartInfo("adb", args)
            { RedirectStandardOutput = true, RedirectStandardError = true, CreateNoWindow = true })!;
        var output = p.StandardOutput.ReadToEndAsync();
        var err = p.StandardError.ReadToEnd();
        p.WaitForExit();
        return (p.ExitCode == 0, output.Result + err);
    }
    catch (Win32Exception) { return (false, "adb not found on PATH"); }
}

static async Task<byte[]?> ReadThumbnail(IRandomAccessStreamReference? r)
{
    if (r == null) return null;
    try
    {
        using var ras = await r.OpenReadAsync();
        using var ms = new MemoryStream();
        await ras.AsStreamForRead().CopyToAsync(ms);
        return ms.Length == 0 ? null : ms.ToArray();
    }
    catch { return null; }
}

static string? NullIfEmpty(string? s) => string.IsNullOrEmpty(s) ? null : s;

static Icon Dot(Color color)
{
    var size = SystemInformation.SmallIconSize.Width;
    using var bmp = new Bitmap(size, size);
    using var g = Graphics.FromImage(bmp);
    g.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
    g.FillEllipse(new SolidBrush(color), size * 0.2f, size * 0.2f, size * 0.6f, size * 0.6f);
    return Icon.FromHandle(bmp.GetHicon());
}
