using System.Net;
using System.Net.Sockets;
using QRCoder;

namespace VibePad.Agent;

internal static class ConnectionQr
{
    internal const int Port = 8765;
    internal static readonly Color Foreground = Color.FromArgb(74, 40, 119);
    internal static readonly Color Background = Color.FromArgb(242, 233, 255);

    internal static string CreatePayload(IPAddress address)
    {
        if (address.AddressFamily != AddressFamily.InterNetwork) throw new ArgumentException("An IPv4 address is required.", nameof(address));
        return $"vibepad://connect?host={address}&port={Port}&v=1";
    }

    internal static Bitmap CreateImage(IPAddress address)
    {
        using var data = QRCodeGenerator.GenerateQrCode(CreatePayload(address), QRCodeGenerator.ECCLevel.Q);
        using var code = new QRCode(data);
        return code.GetGraphic(6, Foreground, Background, drawQuietZones: true);
    }
}
