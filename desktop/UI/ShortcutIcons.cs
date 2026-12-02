using System;
using System.IO;
using System.Runtime.InteropServices;

namespace Notka.Desktop.UI;

internal static class ShortcutIcons
{
    internal enum ShortcutResult
    {
        MissingOrDifferent,
        Updated,
        ReadOnly
    }

    private const int UpdateItem = 8192;
    private const uint UnicodePath = 5;

    [DllImport("shell32.dll", CharSet = CharSet.Unicode)]
    private static extern void SHChangeNotify(int eventId, uint flags, string item, IntPtr reserved);

    internal static void Apply(string appPath, string iconPath)
    {
        Type? shellType = Type.GetTypeFromProgID("WScript.Shell");
        if (shellType == null) return;

        object? shell = Activator.CreateInstance(shellType);
        if (shell == null) return;

        try
        {
            string desktopShortcut = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory),
                "Notka.lnk"
            );
            string taskbarDirectory = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                "Microsoft",
                "Internet Explorer",
                "Quick Launch",
                "User Pinned",
                "TaskBar"
            );

            UpdateTaskbarShortcuts(shell, taskbarDirectory, appPath, iconPath);
            UpdateShortcut(shell, desktopShortcut, appPath, iconPath);
        }
        finally
        {
            Marshal.FinalReleaseComObject(shell);
        }
    }

    internal static void UpdateTaskbarShortcuts(object shell, string directory, string appPath, string iconPath)
    {
        if (!Directory.Exists(directory)) return;

        foreach (string shortcut in Directory.EnumerateFiles(directory, "*.lnk"))
        {
            try
            {
                UpdateShortcut(shell, shortcut, appPath, iconPath);
            }
            catch (COMException)
            {
            }
        }
    }

    internal static ShortcutResult UpdateShortcut(object shell, string path, string appPath, string iconPath)
    {
        if (!File.Exists(path)) return ShortcutResult.MissingOrDifferent;

        dynamic shortcut = ((dynamic)shell).CreateShortcut(path);
        try
        {
            if (!string.Equals(shortcut.TargetPath, appPath, StringComparison.OrdinalIgnoreCase))
                return ShortcutResult.MissingOrDifferent;

            string iconLocation = iconPath + ",0";
            if (!string.Equals((string)shortcut.IconLocation, iconLocation, StringComparison.OrdinalIgnoreCase))
            {
                shortcut.IconLocation = iconLocation;
                try
                {
                    shortcut.Save();
                }
                catch (UnauthorizedAccessException)
                {
                    return ShortcutResult.ReadOnly;
                }
                catch (COMException ex) when (ex.HResult == unchecked((int)0x80070005))
                {
                    return ShortcutResult.ReadOnly;
                }

                SHChangeNotify(UpdateItem, UnicodePath, path, IntPtr.Zero);
            }

            return ShortcutResult.Updated;
        }
        finally
        {
            Marshal.FinalReleaseComObject(shortcut);
        }
    }
}
