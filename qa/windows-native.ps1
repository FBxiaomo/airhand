# Requires explicitly authorized, isolated disposable Windows VM and target test app in foreground.
# Usage: .\qa\windows-native.ps1 -TargetProcessId 1234 -ExpectedTitle 'QA Test' -OutDir qa-out\native -DisposableVm
# This screen-pixel capture is not hidden-window capture: overlay/occlusion is not validated.
# Use only after making sure there are no private apps/notifications in the VM.
param([Parameter(Mandatory)][int]$TargetProcessId,
      [Parameter(Mandatory)][string]$ExpectedTitle,
      [Parameter(Mandatory)][string]$OutDir,
      [Parameter(Mandatory)][switch]$DisposableVm)
$ErrorActionPreference='Stop'
if (-not $DisposableVm) { throw 'Disposable VM confirmation required' }
if (Test-Path -LiteralPath $OutDir) { if (Get-ChildItem -LiteralPath $OutDir -Force | Select-Object -First 1) { throw 'Output must be new/empty' } }
New-Item -ItemType Directory -Path $OutDir -Force | Out-Null
Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName System.Windows.Forms
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class WinQa {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int left, top, right, bottom; }
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint pid);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hwnd, out RECT rc);
  [DllImport("user32.dll")] public static extern bool IsIconic(IntPtr hwnd);
}
"@
$proc=Get-Process -Id $TargetProcessId
$hwnd=$proc.MainWindowHandle
if ($hwnd -eq [IntPtr]::Zero -or [WinQa]::IsIconic($hwnd)) {throw 'Target window unavailable'}
if (-not $proc.MainWindowTitle.Contains($ExpectedTitle)) {throw 'Unexpected test window title'}
if ([WinQa]::GetForegroundWindow() -ne $hwnd) {throw 'Target must already be in foreground'}
[uint32]$ownerId=0
[void][WinQa]::GetWindowThreadProcessId($hwnd,[ref]$ownerId)
if ($ownerId -ne $TargetProcessId) {throw 'Window PID mismatch'}
$rc=New-Object WinQa+RECT
if (-not [WinQa]::GetWindowRect($hwnd,[ref]$rc)) {throw 'Cannot obtain bounds'}
$w=$rc.right-$rc.left; $h=$rc.bottom-$rc.top
if ($w -lt 64 -or $h -lt 64) {throw 'Target bounds invalid'}
$vr=[System.Windows.Forms.SystemInformation]::VirtualScreen
$rect=New-Object System.Drawing.Rectangle($rc.left,$rc.top,$w,$h)
if (-not $vr.Contains($rect)) {throw 'Window partly offscreen'}
$png=Join-Path $OutDir 'window.png'
$bitmap=New-Object System.Drawing.Bitmap($w,$h)
$graphics=[System.Drawing.Graphics]::FromImage($bitmap)
try {
  if ([WinQa]::GetForegroundWindow() -ne $hwnd) {throw 'Foreground changed; capture aborted'}
  $graphics.CopyFromScreen($rc.left,$rc.top,0,0,$bitmap.Size)
  if ([WinQa]::GetForegroundWindow() -ne $hwnd) {throw 'Foreground changed; capture discarded'}
  $bitmap.Save($png,[System.Drawing.Imaging.ImageFormat]::Png)
} finally {$graphics.Dispose();$bitmap.Dispose()}
$item=Get-Item -LiteralPath $png
$sha=(Get-FileHash -LiteralPath $png -Algorithm SHA256).Hash.ToLowerInvariant()
$commit=$null
try {$commit=(git rev-parse HEAD 2>$null)} catch {}
$result=@{schema=1;kind='windows-native-window';runtime='Screen pixels of foreground verified test window; inspect actual PNG for occlusion';sha=$commit;passed=$true;screenshots=@(@{file='window.png';case='window';width=$w;height=$h;bytes=$item.Length;sha256=$sha;checks=@(@{test_title=$ExpectedTitle;foreground_pid_verified=$true})});failures=@()}
[IO.File]::WriteAllText((Join-Path $OutDir 'verification.json'),($result|ConvertTo-Json -Depth 8),[Text.UTF8Encoding]::new($false))
Write-Output 'Captured verified foreground test-window bounds. Inspect actual PNG; no business-flow verification implied.'
