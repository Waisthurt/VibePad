using System.ComponentModel;
using System.IO.Pipes;
using System.Net;
using System.Net.Sockets;
using System.Net.WebSockets;
using System.Text;
using System.Threading.Channels;
using VibePad.Agent;

// dotnet run --project windows/VibePad.Agent.Tests
// No Agent process, real keyboard/mouse events or clipboard operations.
using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(10));
var token = timeout.Token;
var moves = Channel.CreateUnbounded<int>();
var scrolls = Channel.CreateUnbounded<int>();
using var motion = new MouseMotionBuffer((dx, _) =>
{
    moves.Writer.TryWrite(dx);
    if (dx == 1) throw new Win32Exception();
}, delta => scrolls.Writer.TryWrite(delta));
using var clipboard = new ClipboardWorker();
var local = IPAddress.Loopback;
using var udp = new UdpMouseReceiver(new IPEndPoint(local, 0), motion);
var endpoint = new IPEndPoint(local, udp.Port);
using var sender = new UdpClient(AddressFamily.InterNetwork);
var statuses = new List<string>();
var server = new AgentServer(0, clipboard, new InputInjector(), motion, udp, statuses.Add);

// Use real WebSocket framing over a local pipe. The replaced phone deliberately
// never acknowledges the close frame, even as two more phones try to connect.
var pipeName = Guid.NewGuid().ToString("N");
using var agentPipe = new NamedPipeServerStream(pipeName, PipeDirection.InOut, 1, PipeTransmissionMode.Byte, PipeOptions.Asynchronous);
using var phonePipe = new NamedPipeClientStream(".", pipeName, PipeDirection.InOut, PipeOptions.Asynchronous);
await Task.WhenAll(agentPipe.WaitForConnectionAsync(token), phonePipe.ConnectAsync(token));
using var firstSocket = WebSocket.CreateFromStream(agentPipe, true, null, Timeout.InfiniteTimeSpan);
using var first = WebSocket.CreateFromStream(phonePipe, false, null, Timeout.InfiniteTimeSpan);
using var middle = new Phone();
using var latest = new Phone();
var oldSession = server.HandleSocketAsync(firstSocket, local, token, default);
await first.ReceiveAsync(new byte[256], token);
var abandoned = server.HandleSocketAsync(middle, local, token, default);
var current = server.HandleSocketAsync(latest, local, token, default);
var close = await first.ReceiveAsync(new byte[256], token);
Check((int?)close.CloseStatus == 4001, "Replaced phone must be told to stop automatic reconnects");
await Task.WhenAll(oldSession, abandoned, latest.Listening.Task).WaitAsync(token);
Check(!middle.Listening.Task.IsCompleted && latest.AdvertisedUdp, "Only the latest phone should take control");
Check(statuses[^1].StartsWith("已连接"), "A late disconnect must not overwrite the latest status");

// A failed mouse injection must not kill the next frame. Scroll has a separate timer.
await sender.SendAsync([0, 0, 128, 63, 0, 0, 0, 0], 8, endpoint);
Check(await moves.Reader.ReadAsync(token) == 1, "New connection must still accept UDP");
Check(udp.IsActiveFor(local) && !udp.IsScrollActiveFor(local), "Motion fallback only");
await sender.SendAsync([1, 120, 0, 0, 0], 5, endpoint);
Check(await scrolls.Reader.ReadAsync(token) == 120 && udp.IsScrollActiveFor(local), "Flush survives a failed frame");
await Task.Delay(600, token);
Check(!udp.IsActiveFor(local) && !udp.IsScrollActiveFor(local), "WebSocket fallback after UDP goes silent");
latest.SendText("""{"type":"mouse_move","dx":10,"dy":0}""");
Check(await moves.Reader.ReadAsync(token) == 10, "WebSocket motion must reach the injector after UDP stops");
latest.Disconnect();
await current.WaitAsync(token);
Check(latest.CloseCode == 1000 && statuses[^1] == "等待手机连接", "Normal close handshake");

// Leave the original UDP socket bound. A second controller must still accept WS.
using var busyPort = new UdpMouseReceiver(endpoint, motion);
using var wsOnly = new Phone();
var fallback = new AgentServer(0, clipboard, new InputInjector(), motion, busyPort, statuses.Add);
var wsSession = fallback.HandleSocketAsync(wsOnly, local, token, default);
await wsOnly.Listening.Task.WaitAsync(token);
Check(!wsOnly.AdvertisedUdp, "Occupied UDP port must not be advertised");
wsOnly.SendText("""{"type":"mouse_scroll","delta":-120}""");
Check(await scrolls.Reader.ReadAsync(token) == -120, "WebSocket scroll must work with a busy UDP port");
wsOnly.Disconnect();
await wsSession.WaitAsync(token);
Console.WriteLine("VibePad connection tests passed.");

static void Check(bool ok, string message)
{
    if (!ok) throw new InvalidOperationException(message);
}

sealed class Phone : WebSocket
{
    public TaskCompletionSource Listening { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly Channel<byte[]> _commands = Channel.CreateUnbounded<byte[]>();
    public void SendText(string json) => _commands.Writer.TryWrite(Encoding.UTF8.GetBytes(json));
    public void Disconnect() => _commands.Writer.Complete();
    public int? CloseCode { get; private set; }
    public bool AdvertisedUdp { get; private set; }

    public override async Task<WebSocketReceiveResult> ReceiveAsync(ArraySegment<byte> buffer, CancellationToken cancellationToken)
    {
        Listening.TrySetResult();
        if (await _commands.Reader.WaitToReadAsync(cancellationToken) && _commands.Reader.TryRead(out var bytes))
        {
            bytes.CopyTo(buffer.AsMemory());
            return new WebSocketReceiveResult(bytes.Length, WebSocketMessageType.Text, true);
        }
        return new WebSocketReceiveResult(0, WebSocketMessageType.Close, true);
    }

    public override Task SendAsync(ArraySegment<byte> buffer, WebSocketMessageType type, bool end, CancellationToken cancellationToken)
    {
        AdvertisedUdp |= Encoding.UTF8.GetString(buffer).Contains("udp_ready");
        return Task.CompletedTask;
    }

    public override Task CloseOutputAsync(WebSocketCloseStatus status, string? description, CancellationToken cancellationToken)
    {
        CloseCode = (int)status;
        return Task.CompletedTask;
    }

    public override WebSocketState State => WebSocketState.Open;
    public override WebSocketCloseStatus? CloseStatus => null;
    public override string? CloseStatusDescription => null;
    public override string? SubProtocol => null;
    public override void Abort() { }
    public override void Dispose() { }
    public override Task CloseAsync(WebSocketCloseStatus status, string? description, CancellationToken cancellationToken) => throw new NotSupportedException();
}
