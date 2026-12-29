# quiet.ps1 on|off|state: mutes the laptop's speakers for a test, and puts them back
param([string]$to = "state")
Add-Type -TypeDefinition @'
using System; using System.Runtime.InteropServices;
[Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)] interface IVol { int a(); int b(); int c(); int d(float v, Guid g); int e(); int f(); int g(); int h(); int i(); int j(); int k(); int SetMute([MarshalAs(UnmanagedType.Bool)] bool m, Guid g); int GetMute(out bool m); }
[Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)] interface IDev { int Activate(ref Guid id, int ctx, IntPtr p, [MarshalAs(UnmanagedType.IUnknown)] out object o); }
[Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)] interface IEnum { int x(); int GetDefaultAudioEndpoint(int flow, int role, out IDev d); }
[ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")] class Enumr {}
public class Vol { static IVol V() { IDev d; Marshal.ThrowExceptionForHR(((IEnum)new Enumr()).GetDefaultAudioEndpoint(0, 1, out d)); Guid id = typeof(IVol).GUID; object o; Marshal.ThrowExceptionForHR(d.Activate(ref id, 23, IntPtr.Zero, out o)); return (IVol)o; }
  public static bool Muted { get { bool m; V().GetMute(out m); return m; } set { V().SetMute(value, Guid.Empty); } } }
'@
if ($to -eq "on") { [Vol]::Muted = $true } elseif ($to -eq "off") { [Vol]::Muted = $false }
"laptop muted: $([Vol]::Muted)"
