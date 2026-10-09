using System.Drawing.Drawing2D;

namespace VibePad.Agent;

internal sealed class RoundedPanel : Panel
{
    private Color _fillColor = Color.FromArgb(30, 27, 35);
    private Color _strokeColor = Color.FromArgb(53, 47, 62);
    public Color FillColor { get => _fillColor; set { _fillColor = value; Invalidate(); } }
    public Color StrokeColor { get => _strokeColor; set { _strokeColor = value; Invalidate(); } }

    public RoundedPanel()
    {
        SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw | ControlStyles.SupportsTransparentBackColor, true);
        BackColor = Color.Transparent;
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
        using var path = WindowDrawing.RoundedPath(new RectangleF(0.5f, 0.5f, Width - 1, Height - 1), 16f * DeviceDpi / 96f);
        using var fill = new SolidBrush(FillColor);
        using var stroke = new Pen(StrokeColor);
        e.Graphics.FillPath(fill, path);
        e.Graphics.DrawPath(stroke, path);
    }
}

internal sealed class RoundedButton : Button
{
    private bool _hovered;
    private bool _pressed;
    public Color FillColor { get; set; } = Color.FromArgb(40, 35, 48);
    public Color StrokeColor { get; set; } = Color.FromArgb(66, 57, 80);
    public bool LeftAligned { get; set; }

    public RoundedButton()
    {
        FlatStyle = FlatStyle.Flat;
        FlatAppearance.BorderSize = 0;
        UseVisualStyleBackColor = false;
        Cursor = Cursors.Hand;
        SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw | ControlStyles.SupportsTransparentBackColor, true);
        BackColor = Color.Transparent;
    }

    protected override void OnPaintBackground(PaintEventArgs e)
    {
        // Use the card's painted surface rather than WinForms' transparent
        // Button background, which can produce black pixels in a live window.
        for (var parent = Parent; parent is not null; parent = parent.Parent)
        {
            if (parent is RoundedPanel panel) { e.Graphics.Clear(panel.FillColor); return; }
            if (parent.BackColor.A == 255) { e.Graphics.Clear(parent.BackColor); return; }
        }
        e.Graphics.Clear(SystemColors.Control);
    }

    private void UpdateRoundedRegion()
    {
        if (Width <= 0 || Height <= 0) return;
        // Clip the native button window too, so its rectangular background can
        // never appear outside the rounded outline during redraws.
        using var path = WindowDrawing.RoundedPath(new RectangleF(0, 0, Width, Height), 9f * DeviceDpi / 96f);
        var previous = Region;
        Region = new Region(path);
        previous?.Dispose();
    }

    protected override void OnSizeChanged(EventArgs e) { base.OnSizeChanged(e); UpdateRoundedRegion(); }
    protected override void OnHandleCreated(EventArgs e) { base.OnHandleCreated(e); UpdateRoundedRegion(); }
    protected override void OnDpiChangedAfterParent(EventArgs e) { base.OnDpiChangedAfterParent(e); UpdateRoundedRegion(); }

    public override Size GetPreferredSize(Size proposedSize)
    {
        var text = TextRenderer.MeasureText(Text, Font, Size.Empty, TextFormatFlags.SingleLine);
        var scale = DeviceDpi / 96f;
        return new Size(Math.Max(MinimumSize.Width, text.Width + (int)(24 * scale)),
            Math.Max(MinimumSize.Height, text.Height + (int)(12 * scale)));
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
        var fillColor = _pressed ? ControlPaint.Light(FillColor, 0.15f) : _hovered ? ControlPaint.Light(FillColor, 0.07f) : FillColor;
        using var path = WindowDrawing.RoundedPath(new RectangleF(0.5f, 0.5f, Width - 1, Height - 1), 9f * DeviceDpi / 96f);
        using var fill = new SolidBrush(fillColor);
        using var border = new Pen(StrokeColor);
        e.Graphics.FillPath(fill, path);
        e.Graphics.DrawPath(border, path);
        var inset = (int)(12f * DeviceDpi / 96f);
        var bounds = new Rectangle(inset, 0, Math.Max(0, Width - inset * 2), Height);
        var flags = TextFormatFlags.SingleLine | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | (LeftAligned ? TextFormatFlags.Left : TextFormatFlags.HorizontalCenter);
        TextRenderer.DrawText(e.Graphics, Text, Font, bounds, Enabled ? ForeColor : Color.FromArgb(135, 125, 148), flags);
        if (Focused && ShowFocusCues) ControlPaint.DrawFocusRectangle(e.Graphics, Rectangle.Inflate(ClientRectangle, -5, -5), ForeColor, fillColor);
    }

    protected override void OnMouseEnter(EventArgs e) { _hovered = true; Invalidate(); base.OnMouseEnter(e); }
    protected override void OnMouseLeave(EventArgs e) { _hovered = false; _pressed = false; Invalidate(); base.OnMouseLeave(e); }
    protected override void OnMouseDown(MouseEventArgs e) { _pressed = e.Button == MouseButtons.Left; Invalidate(); base.OnMouseDown(e); }
    protected override void OnMouseUp(MouseEventArgs e) { _pressed = false; Invalidate(); base.OnMouseUp(e); }
    protected override void OnGotFocus(EventArgs e) { Invalidate(); base.OnGotFocus(e); }
    protected override void OnLostFocus(EventArgs e) { Invalidate(); base.OnLostFocus(e); }
}

internal static class WindowDrawing
{
    internal static GraphicsPath RoundedPath(RectangleF bounds, float radius)
    {
        var path = new GraphicsPath();
        var diameter = Math.Max(1, Math.Min(radius * 2, Math.Min(bounds.Width, bounds.Height)));
        path.AddArc(bounds.Left, bounds.Top, diameter, diameter, 180, 90);
        path.AddArc(bounds.Right - diameter, bounds.Top, diameter, diameter, 270, 90);
        path.AddArc(bounds.Right - diameter, bounds.Bottom - diameter, diameter, diameter, 0, 90);
        path.AddArc(bounds.Left, bounds.Bottom - diameter, diameter, diameter, 90, 90);
        path.CloseFigure();
        return path;
    }
}

internal sealed class DarkMenuColors : ProfessionalColorTable
{
    public override Color ToolStripDropDownBackground => Color.FromArgb(30, 27, 35);
    public override Color MenuBorder => Color.FromArgb(66, 57, 80);
    public override Color MenuItemBorder => Color.FromArgb(86, 70, 109);
    public override Color MenuItemSelected => Color.FromArgb(54, 46, 66);
    public override Color MenuItemSelectedGradientBegin => MenuItemSelected;
    public override Color MenuItemSelectedGradientEnd => MenuItemSelected;
    public override Color CheckBackground => MenuItemSelected;
    public override Color CheckSelectedBackground => MenuItemSelected;
    public override Color CheckPressedBackground => MenuItemSelected;
}
