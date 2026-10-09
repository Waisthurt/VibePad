using System.Net;
using System.Net.NetworkInformation;
using System.Runtime.InteropServices;

namespace VibePad.Agent;

internal sealed class StatusForm : Form
{
    private static readonly Icon AppIcon = LoadAppIcon();
    private static readonly Color Background = Color.FromArgb(18, 16, 22);
    private static readonly Color Surface = Color.FromArgb(30, 27, 35);
    private static readonly Color Primary = Color.FromArgb(185, 154, 255);
    private static readonly Color OnSurface = Color.FromArgb(234, 228, 238);
    private static readonly Color Muted = Color.FromArgb(160, 151, 173);
    private static readonly Color Green = Color.FromArgb(133, 213, 172);

    private readonly RoundedPanel _connectionCard = new() { Dock = DockStyle.Fill, AutoSize = true, Padding = new Padding(18, 14, 18, 14), Margin = new Padding(0, 0, 0, 12) };
    private readonly Label _status = MakeLabel("", 10.5f, FontStyle.Bold, Primary);
    private readonly Label _statusDetail = MakeLabel("", 9, FontStyle.Regular, Muted);
    private readonly RoundedPanel _ipCard = new() { Dock = DockStyle.Fill, AutoSize = true, Padding = new Padding(18), Margin = new Padding(0, 0, 0, 16) };
    private readonly Label _ipLabel = MakeLabel("", 21, FontStyle.Bold, Primary);
    private readonly Label _networkLabel = MakeLabel("", 9, FontStyle.Regular, Muted);
    private readonly Label _recommendationLabel = MakeLabel("电脑 IP 地址", 9, FontStyle.Regular, Muted);
    private readonly PictureBox _connectionQr = new() { Dock = DockStyle.Fill, SizeMode = PictureBoxSizeMode.Zoom, BackColor = ConnectionQr.Background, AccessibleName = "手机扫码连接二维码" };
    private readonly RoundedPanel _qrFrame = new() { Size = new Size(156, 156), Padding = new Padding(6), FillColor = ConnectionQr.Background, StrokeColor = ConnectionQr.Background, Margin = Padding.Empty };
    private readonly Label _qrEmpty = new() { Text = "连接网络后\n显示二维码", TextAlign = ContentAlignment.MiddleCenter, Dock = DockStyle.Fill, ForeColor = Muted, BackColor = Surface, Font = new Font("Segoe UI", 9) };
    private readonly Label _qrHint = MakeLabel("手机点击扫码图标", 9, FontStyle.Regular, Muted);
    private readonly RoundedButton _ipSelector = new() { AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, Anchor = AnchorStyles.Top | AnchorStyles.Left, MinimumSize = new Size(88, 34), LeftAligned = true, ForeColor = OnSurface, Font = new Font("Segoe UI", 9), Margin = new Padding(0, 0, 0, 12) };
    private readonly RoundedButton _copyButton = new() { Text = "复制地址", Width = 88, Height = 32, MinimumSize = new Size(88, 32), ForeColor = Primary, Font = new Font("Segoe UI", 9), Margin = new Padding(0, 8, 0, 16) };
    private readonly System.Windows.Forms.Timer _copyTimer = new() { Interval = 1500 };
    private readonly System.Windows.Forms.Timer _addressTimer = new() { Interval = 5000 };
    private readonly ContextMenuStrip _networkMenu = new() { BackColor = Surface, ForeColor = OnSurface, ShowImageMargin = false, Font = new Font("Segoe UI", 9.5f), Renderer = new ToolStripProfessionalRenderer(new DarkMenuColors()) };
    private readonly PictureBox _brandIcon;
    private IReadOnlyList<LocalNetworkAddress> _addresses = Array.Empty<LocalNetworkAddress>();

    public StatusForm(IReadOnlyList<LocalNetworkAddress> addresses, Action<bool> setStartup, Action exit)
    {
        SuspendLayout();
        Text = "VibePad Agent";
        Icon = AppIcon;
        Font = new Font("Segoe UI", 9);
        AutoScaleDimensions = new SizeF(96, 96);
        AutoScaleMode = AutoScaleMode.Dpi;
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        ClientSize = new Size(480, 440);
        MinimumSize = new Size(Width, 0);
        AutoSize = true;
        AutoSizeMode = AutoSizeMode.GrowAndShrink;
        AutoScroll = true;
        BackColor = Background;
        ForeColor = OnSurface;

        var main = StackTable();
        main.Dock = DockStyle.Top;
        main.MaximumSize = new Size(ClientSize.Width, 0);
        ClientSizeChanged += (_, _) => main.MaximumSize = new Size(ClientSize.Width, 0);
        main.Padding = new Padding(20, 22, 20, 20);
        Controls.Add(main);

        var header = new TableLayoutPanel { Dock = DockStyle.Fill, AutoSize = true, ColumnCount = 2, RowCount = 1, Margin = new Padding(0, 0, 0, 20) };
        header.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));
        header.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        _brandIcon = new PictureBox { Image = Icon.ToBitmap(), Size = new Size(40, 40), SizeMode = PictureBoxSizeMode.Zoom, Margin = new Padding(0, 6, 12, 0) };
        header.Controls.Add(_brandIcon, 0, 0);
        var brand = StackTable();
        brand.Controls.Add(MakeLabel("VibePad", 22, FontStyle.Bold, Primary));
        brand.Controls.Add(MakeLabel("把手机变成电脑的输入助手", 9, FontStyle.Regular, Muted));
        header.Controls.Add(brand, 1, 0);
        main.Controls.Add(header);

        var statusLayout = StackTable();
        _status.Margin = new Padding(0, 0, 0, 5);
        statusLayout.Controls.Add(_status);
        statusLayout.Controls.Add(_statusDetail);
        _connectionCard.Controls.Add(statusLayout);
        main.Controls.Add(_connectionCard);

        var connectionLayout = StackTable();
        var heading = MakeLabel("连接这台电脑", 11.5f, FontStyle.Bold, OnSurface);
        heading.Margin = new Padding(0, 0, 0, 16);
        connectionLayout.Controls.Add(heading);
        var body = new TableLayoutPanel { AutoSize = true, Dock = DockStyle.Fill, ColumnCount = 2, RowCount = 1, Margin = Padding.Empty };
        body.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        body.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 156));
        var addressColumn = StackTable();
        addressColumn.Margin = new Padding(0, 0, 16, 0);
        _recommendationLabel.Margin = new Padding(0, 0, 0, 5);
        addressColumn.Controls.Add(_recommendationLabel);
        addressColumn.Controls.Add(_ipLabel);
        addressColumn.Controls.Add(_copyButton);
        addressColumn.Controls.Add(_ipSelector);
        _networkLabel.Margin = new Padding(0, 0, 0, 12);
        addressColumn.Controls.Add(_networkLabel);
        addressColumn.Controls.Add(MakeLabel("同一 Wi-Fi 或手机热点\n扫码后自动连接，也可手动输入 IP", 9, FontStyle.Regular, Muted));
        body.Controls.Add(addressColumn, 0, 0);
        var qrColumn = StackTable();
        qrColumn.Dock = DockStyle.None;
        _qrFrame.Controls.Add(_connectionQr);
        _qrFrame.Controls.Add(_qrEmpty);
        qrColumn.Controls.Add(_qrFrame);
        _qrHint.Margin = new Padding(0, 10, 0, 0);
        _qrHint.Anchor = AnchorStyles.None;
        qrColumn.Controls.Add(_qrHint);
        body.Controls.Add(qrColumn, 1, 0);
        connectionLayout.Controls.Add(body);
        _ipCard.Controls.Add(connectionLayout);
        main.Controls.Add(_ipCard);

        var footer = new TableLayoutPanel { AutoSize = true, Dock = DockStyle.Fill, ColumnCount = 2, RowCount = 2, Margin = Padding.Empty };
        footer.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        footer.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));
        var startup = new CheckBox { Text = "开机自动启动", AutoSize = true, Checked = StartupRegistration.IsEnabled(), ForeColor = Muted, FlatStyle = FlatStyle.Flat, Margin = new Padding(0, 8, 0, 0), Cursor = Cursors.Hand };
        startup.CheckedChanged += (_, _) => setStartup(startup.Checked);
        var quit = new RoundedButton { Text = "退出程序", Width = 88, Height = 32, ForeColor = Muted, Font = Font, Margin = Padding.Empty, FillColor = Background, StrokeColor = Color.FromArgb(53, 47, 62) };
        quit.Click += (_, _) => exit();
        footer.Controls.Add(startup, 0, 0);
        footer.Controls.Add(quit, 1, 0);
        var footerHint = MakeLabel("关闭窗口后，会继续在系统托盘运行", 8.5f, FontStyle.Regular, Muted);
        footerHint.Margin = new Padding(0, 12, 0, 0);
        footer.Controls.Add(footerHint, 0, 1);
        footer.SetColumnSpan(footerHint, 2);
        main.Controls.Add(footer);

        _copyButton.Click += (_, _) => CopyAddress();
        _ipLabel.Cursor = Cursors.Hand;
        _ipLabel.Click += (_, _) => CopyAddress();
        _copyTimer.Tick += (_, _) => { _copyButton.Text = "复制地址"; _copyTimer.Stop(); };
        _ipSelector.Click += (_, _) => _networkMenu.Show(_ipSelector, new Point(0, _ipSelector.Height));
        _ipSelector.AccessibleName = "选择连接网络";
        addressColumn.SizeChanged += (_, _) =>
        {
            var width = addressColumn.ClientSize.Width;
            if (width <= 0) return;
            foreach (var label in addressColumn.Controls.OfType<Label>()) label.MaximumSize = new Size(width, 0);
        };
        statusLayout.SizeChanged += (_, _) =>
        {
            if (statusLayout.ClientSize.Width > 0) _statusDetail.MaximumSize = new Size(statusLayout.ClientSize.Width, 0);
        };
        RefreshAddresses(addresses);
        _addressTimer.Tick += (_, _) =>
        {
            var updated = Program.LocalIpv4Addresses().ToArray();
            if (!_addresses.SequenceEqual(updated)) RefreshAddresses(updated);
        };
        _addressTimer.Start();
        SetStatus("等待手机连接");
        ResumeLayout(true);
    }

    private static Label MakeLabel(string text, float size, FontStyle style, Color color) => new() { Text = text, AutoSize = true, ForeColor = color, BackColor = Color.Transparent, Font = new Font("Segoe UI", size, style), Margin = Padding.Empty };

    private static Icon LoadAppIcon()
    {
        using var stream = typeof(StatusForm).Assembly.GetManifestResourceStream("VibePad.Icon");
        if (stream is null) return SystemIcons.Application;
        using var icon = new Icon(stream);
        return (Icon)icon.Clone();
    }

    private static TableLayoutPanel StackTable()
    {
        var table = new TableLayoutPanel { AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, Dock = DockStyle.Fill, ColumnCount = 1, Margin = Padding.Empty, Padding = Padding.Empty };
        table.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        return table;
    }

    private void CopyAddress()
    {
        if (_addresses.Count == 0) return;
        try
        {
            Clipboard.SetText(_ipLabel.Text);
            _copyButton.Text = "已复制 ✓";
            _copyTimer.Stop();
            _copyTimer.Start();
        }
        catch (ExternalException) { _copyButton.Text = "稍后重试"; _copyTimer.Start(); }
    }

    private void RefreshAddresses(IReadOnlyList<LocalNetworkAddress> addresses)
    {
        var previousAddress = _ipLabel.Text;
        _addresses = addresses;
        _networkMenu.Items.Clear();
        foreach (var address in addresses)
        {
            var item = new ToolStripMenuItem($"{FriendlyNetworkName(address.InterfaceType)}   {address.Address}") { ForeColor = OnSurface };
            item.Click += (_, _) => SetConnectionAddress(address);
            _networkMenu.Items.Add(item);
        }
        _ipSelector.Visible = addresses.Count > 1;
        _networkLabel.Visible = addresses.Count <= 1;
        _connectionQr.Visible = addresses.Count > 0;
        _qrEmpty.Visible = addresses.Count == 0;
        _qrFrame.FillColor = addresses.Count > 0 ? ConnectionQr.Background : Surface;
        _qrFrame.StrokeColor = addresses.Count > 0 ? ConnectionQr.Background : Color.FromArgb(53, 47, 62);
        _qrEmpty.BringToFront();
        _copyButton.Enabled = addresses.Count > 0;
        _copyButton.Text = "复制地址";
        if (addresses.Count == 0)
        {
            _ipLabel.Text = "暂无网络";
            _recommendationLabel.Text = "请先连接 Wi-Fi 或网线";
            _networkLabel.Text = "未检测到局域网地址";
            _connectionQr.Image?.Dispose();
            _connectionQr.Image = null;
        }
        else
        {
            _recommendationLabel.Text = "电脑 IP 地址";
            SetConnectionAddress(addresses.FirstOrDefault(a => a.Address.ToString() == previousAddress) ?? addresses[0]);
        }
    }

    private void SetConnectionAddress(LocalNetworkAddress address)
    {
        _ipLabel.Text = address.Address.ToString();
        _networkLabel.Text = $"当前网络：{FriendlyNetworkName(address.InterfaceType)}";
        _ipSelector.Text = $"{FriendlyNetworkName(address.InterfaceType)}  ▾";
        foreach (ToolStripMenuItem item in _networkMenu.Items) item.Checked = item.Text?.EndsWith(address.Address.ToString(), StringComparison.Ordinal) == true;
        var image = ConnectionQr.CreateImage(address.Address);
        var previousImage = _connectionQr.Image;
        _connectionQr.Image = image;
        previousImage?.Dispose();
    }

    private static string FriendlyNetworkName(NetworkInterfaceType type) => type == NetworkInterfaceType.Wireless80211 ? "Wi-Fi" : type == NetworkInterfaceType.Ethernet ? "以太网" : "网络";

    public void SetStatus(string status)
    {
        if (status.StartsWith("已连接：", StringComparison.Ordinal))
        {
            var phone = status["已连接：".Length..];
            if (IPAddress.TryParse(phone, out var address) && address.IsIPv4MappedToIPv6) phone = address.MapToIPv4().ToString();
            _status.Text = "●  手机已连接";
            _status.ForeColor = Green;
            _connectionCard.StrokeColor = Color.FromArgb(48, 73, 62);
            _statusDetail.Text = $"{phone}  ·  可以开始在手机端输入";
        }
        else if (status.Contains("失败", StringComparison.Ordinal) || status.Contains("错误", StringComparison.Ordinal))
        {
            _status.Text = "●  连接遇到问题";
            _status.ForeColor = Color.FromArgb(240, 159, 146);
            _connectionCard.StrokeColor = Color.FromArgb(88, 52, 54);
            _statusDetail.Text = status;
        }
        else
        {
            _status.Text = "●  等待手机连接";
            _status.ForeColor = Primary;
            _connectionCard.StrokeColor = Color.FromArgb(53, 47, 62);
            _statusDetail.Text = "在手机端点击扫码图标，对准下方二维码";
        }
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing)
        {
            _addressTimer.Dispose(); _copyTimer.Dispose(); _networkMenu.Dispose();
            _connectionQr.Image?.Dispose(); _brandIcon.Image?.Dispose();
        }
        base.Dispose(disposing);
    }

    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(nint hwnd, int attribute, ref int value, int valueSize);

    protected override void OnHandleCreated(EventArgs e)
    {
        base.OnHandleCreated(e);
        var dark = 1;
        var caption = ColorTranslator.ToWin32(Background);
        var text = ColorTranslator.ToWin32(OnSurface);
        DwmSetWindowAttribute(Handle, 20, ref dark, sizeof(int));
        DwmSetWindowAttribute(Handle, 35, ref caption, sizeof(int));
        DwmSetWindowAttribute(Handle, 36, ref text, sizeof(int));
    }
}
