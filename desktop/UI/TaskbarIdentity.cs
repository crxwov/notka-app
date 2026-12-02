using System;
using System.Runtime.InteropServices;

namespace Notka.Desktop.UI;

internal static class TaskbarIdentity
{
    private const ushort VT_LPWSTR = 31;
    private static readonly Guid AppModel = new("9f4c2855-9f79-4b39-a8d0-e1d42de1d5f3");

    [StructLayout(LayoutKind.Sequential)]
    private struct PropertyKey
    {
        internal Guid Format;
        internal uint Id;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct PropertyValue
    {
        internal ushort Type;
        private ushort _reserved1;
        private ushort _reserved2;
        private ushort _reserved3;
        internal IntPtr Text;
        private IntPtr _unionPadding;
    }

    [ComImport]
    [Guid("886d8eeb-8cf2-4446-8d02-cdba1dbdcf99")]
    [InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IPropertyStore
    {
        [PreserveSig]
        int GetCount(out uint count);

        [PreserveSig]
        int GetAt(uint index, out PropertyKey key);

        [PreserveSig]
        int GetValue(ref PropertyKey key, out PropertyValue value);

        [PreserveSig]
        int SetValue(ref PropertyKey key, ref PropertyValue value);
    }

    [DllImport("shell32.dll")]
    private static extern int SHGetPropertyStoreForWindow(IntPtr window, ref Guid iid, out IPropertyStore store);

    internal static void Set(IntPtr window, string? appPath, string? iconPath)
    {
        Guid iid = typeof(IPropertyStore).GUID;
        Marshal.ThrowExceptionForHR(SHGetPropertyStoreForWindow(window, ref iid, out IPropertyStore store));
        try
        {
            Write(store, 2, appPath == null ? null : $"\"{appPath}\"");
            Write(store, 3, iconPath == null ? null : iconPath + ",0");
            Write(store, 4, appPath == null ? null : "Notka");
            Write(store, 5, appPath == null ? null : "Notka.MusicPlayer");
        }
        finally
        {
            Marshal.ReleaseComObject(store);
        }
    }

    private static void Write(IPropertyStore store, uint id, string? text)
    {
        var key = new PropertyKey { Format = AppModel, Id = id };
        PropertyValue value = default;
        if (text != null)
        {
            value.Type = VT_LPWSTR;
            value.Text = Marshal.StringToCoTaskMemUni(text);
        }

        try
        {
            Marshal.ThrowExceptionForHR(store.SetValue(ref key, ref value));
        }
        finally
        {
            Marshal.FreeCoTaskMem(value.Text);
        }
    }
}
