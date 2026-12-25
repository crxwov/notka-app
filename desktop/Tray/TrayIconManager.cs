using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Windows.Forms;

namespace Notka.Desktop.Tray;

public sealed class TrayIconManager : IDisposable
{
    private static readonly Color MenuBg = Color.FromArgb(20, 20, 24);
    private static readonly Color MenuBorderColor = Color.FromArgb(48, 48, 60);
    private static readonly Color MenuHoverBg = Color.FromArgb(46, 46, 58);
    private static readonly Color MenuPressedBg = Color.FromArgb(36, 36, 46);
    private static readonly Color MenuSeparatorColor = Color.FromArgb(44, 44, 54);
    private static readonly Color TextPrimary = Color.FromArgb(245, 243, 248);
    private static readonly Color TextMuted = Color.FromArgb(148, 146, 160);

    private readonly NotifyIcon _notifyIcon;
    private readonly ContextMenuStrip _contextMenu;
    private readonly Font _menuFont;
    private readonly Font _boldFont;
    private readonly ToolStripMenuItem _itemTrackInfo;
    private readonly ToolStripMenuItem _itemPlayPause;
    private readonly ToolStripMenuItem _itemNext;
    private readonly ToolStripMenuItem _itemPrev;
    private readonly ToolStripMenuItem _itemShow;
    private readonly ToolStripMenuItem _itemDiscord;
    private readonly ToolStripMenuItem _itemCheckUpdate;
    private readonly ToolStripMenuItem _itemExit;

    private bool _isPlaying;
    private bool _isDisposed;

    public event Action<string>? MediaCommandRequested;
    public event Action? RestoreWindowRequested;
    public event Action? ToggleDiscordRequested;
    public event Action? CheckUpdateRequested;
    public event Action? ExitRequested;

    public TrayIconManager(Icon appIcon)
    {
        _menuFont = new Font("Segoe UI", 9.5f, FontStyle.Regular);
        _boldFont = new Font("Segoe UI", 9.5f, FontStyle.Bold);

        _contextMenu = new ContextMenuStrip
        {
            Renderer = new DarkMenuRenderer(),
            ShowImageMargin = false,
            BackColor = MenuBg,
            ForeColor = TextPrimary,
            Font = _menuFont,
            Padding = new Padding(4, 6, 4, 6)
        };

        var itemPadding = new Padding(4, 3, 8, 3);

        _itemTrackInfo = new ToolStripMenuItem("Notka")
        {
            Enabled = false,
            ForeColor = TextMuted,
            Padding = itemPadding
        };

        _itemPlayPause = new ToolStripMenuItem("▶  Воспроизведение", null, (_, _) => MediaCommandRequested?.Invoke("toggle")) { Padding = itemPadding };
        _itemNext = new ToolStripMenuItem("⏭  Следующий трек", null, (_, _) => MediaCommandRequested?.Invoke("next")) { Padding = itemPadding };
        _itemPrev = new ToolStripMenuItem("⏮  Предыдущий трек", null, (_, _) => MediaCommandRequested?.Invoke("prev")) { Padding = itemPadding };

        _itemDiscord = new ToolStripMenuItem("✓  Активность в Discord", null, (_, _) => ToggleDiscordRequested?.Invoke()) { Padding = itemPadding };
        _itemCheckUpdate = new ToolStripMenuItem("Проверить обновления", null, (_, _) => CheckUpdateRequested?.Invoke()) { Padding = itemPadding };

        _itemShow = new ToolStripMenuItem("Развернуть Notka", null, (_, _) => RestoreWindowRequested?.Invoke())
        {
            Font = _boldFont,
            Padding = itemPadding
        };

        _itemExit = new ToolStripMenuItem("Выход", null, (_, _) => ExitRequested?.Invoke()) { Padding = itemPadding };

        _contextMenu.Items.Add(_itemTrackInfo);
        _contextMenu.Items.Add(new ToolStripSeparator());
        _contextMenu.Items.Add(_itemPlayPause);
        _contextMenu.Items.Add(_itemNext);
        _contextMenu.Items.Add(_itemPrev);
        _contextMenu.Items.Add(new ToolStripSeparator());
        _contextMenu.Items.Add(_itemDiscord);
        _contextMenu.Items.Add(_itemCheckUpdate);
        _contextMenu.Items.Add(new ToolStripSeparator());
        _contextMenu.Items.Add(_itemShow);
        _contextMenu.Items.Add(new ToolStripSeparator());
        _contextMenu.Items.Add(_itemExit);

        _notifyIcon = new NotifyIcon
        {
            Icon = appIcon,
            Text = "Notka",
            ContextMenuStrip = _contextMenu,
            Visible = true
        };

        _notifyIcon.DoubleClick += (_, _) => RestoreWindowRequested?.Invoke();
        _notifyIcon.MouseClick += (_, e) =>
        {
            if (e.Button == MouseButtons.Left)
            {
                RestoreWindowRequested?.Invoke();
            }
        };
    }

    public void SetDiscordState(bool enabled)
    {
        _itemDiscord.Text = enabled ? "✓  Активность в Discord" : "    Активность в Discord";
    }

    public void UpdateTrack(string title, string artist, bool isPlaying)
    {
        _isPlaying = isPlaying;
        _itemPlayPause.Text = isPlaying ? "⏸  Пауза" : "▶  Воспроизведение";

        string trackText = string.IsNullOrWhiteSpace(artist)
            ? (string.IsNullOrWhiteSpace(title) ? "Notka" : title)
            : $"{artist} — {title}";

        _itemTrackInfo.Text = trackText.Length > 40 ? trackText[..37] + "..." : trackText;

        string tooltip = $"Notka: {trackText}";
        if (tooltip.Length >= 64) tooltip = tooltip[..60] + "...";
        _notifyIcon.Text = tooltip;
    }

    public void SetAppIcon(Icon icon) => _notifyIcon.Icon = icon;

    public void ShowBalloon(string title, string message, ToolTipIcon icon = ToolTipIcon.Info)
    {
        try
        {
            _notifyIcon.ShowBalloonTip(3000, title, message, icon);
        }
        catch { /* ignore */ }
    }

    public void Dispose()
    {
        if (_isDisposed) return;
        _isDisposed = true;

        _notifyIcon.Visible = false;
        _notifyIcon.Dispose();
        _contextMenu.Dispose();
        _boldFont.Dispose();
        _menuFont.Dispose();
    }

    private sealed class DarkMenuRenderer : ToolStripProfessionalRenderer
    {
        public DarkMenuRenderer() : base(new DarkColorTable())
        {
            RoundedEdges = false;
        }

        protected override void OnRenderItemText(ToolStripItemTextRenderEventArgs e)
        {
            e.TextColor = e.Item.Enabled ? TextPrimary : TextMuted;
            base.OnRenderItemText(e);
        }

        protected override void OnRenderMenuItemBackground(ToolStripItemRenderEventArgs e)
        {
            var g = e.Graphics;
            var rect = new Rectangle(4, 1, Math.Max(0, e.Item.Width - 8), Math.Max(0, e.Item.Height - 2));
            if (e.Item.Selected && e.Item.Enabled)
            {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                using var path = RoundedRect(rect, 5);
                using var brush = new SolidBrush(e.Item.Pressed ? MenuPressedBg : MenuHoverBg);
                g.FillPath(brush, path);
            }
            else
            {
                using var bg = new SolidBrush(MenuBg);
                g.FillRectangle(bg, 0, 0, e.Item.Width, e.Item.Height);
            }
        }

        protected override void OnRenderSeparator(ToolStripSeparatorRenderEventArgs e)
        {
            int y = e.Item.Height / 2;
            using var pen = new Pen(MenuSeparatorColor, 1);
            e.Graphics.DrawLine(pen, 10, y, Math.Max(10, e.Item.Width - 10), y);
        }

        protected override void OnRenderToolStripBorder(ToolStripRenderEventArgs e)
        {
            var rect = new Rectangle(0, 0, e.AffectedBounds.Width - 1, e.AffectedBounds.Height - 1);
            using var pen = new Pen(MenuBorderColor, 1);
            e.Graphics.DrawRectangle(pen, rect);
        }

        private static GraphicsPath RoundedRect(Rectangle bounds, int radius)
        {
            int d = radius * 2;
            var path = new GraphicsPath();
            path.AddArc(bounds.X, bounds.Y, d, d, 180, 90);
            path.AddArc(bounds.Right - d, bounds.Y, d, d, 270, 90);
            path.AddArc(bounds.Right - d, bounds.Bottom - d, d, d, 0, 90);
            path.AddArc(bounds.X, bounds.Bottom - d, d, d, 90, 90);
            path.CloseFigure();
            return path;
        }
    }

    // Modern dark theme color palette for context menu
    private sealed class DarkColorTable : ProfessionalColorTable
    {
        public override Color MenuBorder => MenuBorderColor;
        public override Color ToolStripDropDownBackground => MenuBg;
        public override Color MenuItemSelected => MenuHoverBg;
        public override Color MenuItemBorder => Color.Transparent;
        public override Color MenuItemSelectedGradientBegin => MenuHoverBg;
        public override Color MenuItemSelectedGradientEnd => MenuHoverBg;
        public override Color MenuItemPressedGradientBegin => MenuPressedBg;
        public override Color MenuItemPressedGradientEnd => MenuPressedBg;
        public override Color SeparatorDark => MenuSeparatorColor;
        public override Color SeparatorLight => MenuBg;
        public override Color ImageMarginGradientBegin => MenuBg;
        public override Color ImageMarginGradientMiddle => MenuBg;
        public override Color ImageMarginGradientEnd => MenuBg;
    }
}
