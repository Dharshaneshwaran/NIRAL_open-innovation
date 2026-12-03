# Starts the HyperMind worker, API and web app in three windows (Windows, development).
# Usage (repo root):  powershell -ExecutionPolicy Bypass -File tools\dev-windows.ps1
# Each window turns off console QuickEdit: with it on, clicking inside a console window pauses
# the program writing to it, which looked like the API "hanging".
$root = Split-Path -Parent $PSScriptRoot
$noQuickEdit = @'
Add-Type -Namespace HM -Name Console -MemberDefinition '
[DllImport("kernel32.dll")] public static extern System.IntPtr GetStdHandle(int h);
[DllImport("kernel32.dll")] public static extern bool GetConsoleMode(System.IntPtr h, out uint m);
[DllImport("kernel32.dll")] public static extern bool SetConsoleMode(System.IntPtr h, uint m);';
$h = [HM.Console]::GetStdHandle(-10); $m = 0; [void][HM.Console]::GetConsoleMode($h, [ref]$m);
[void][HM.Console]::SetConsoleMode($h, ($m -band (-bnot 0x40)) -bor 0x80);
'@
$loadEnv = "Get-Content '$root\.env' | ? { `$_ -match '^[A-Z_]+=' } | % { `$k,`$v = `$_ -split '=',2; Set-Item -Path ('env:'+`$k) -Value `$v };"
$windows = @(
    @{ Title = 'HyperMind worker'; Dir = 'services\worker'; Cmd = 'python -m uv run --env-file ../../.env hypermind-worker' },
    @{ Title = 'HyperMind API';    Dir = 'services\api';    Cmd = "$loadEnv `$env:CARGO_TARGET_DIR='target/cli'; cargo run" },
    @{ Title = 'HyperMind web';    Dir = 'apps\web';        Cmd = 'bun run dev' }
)
foreach ($w in $windows) {
    $script = "$noQuickEdit `$host.UI.RawUI.WindowTitle='$($w.Title)'; Set-Location '$root\$($w.Dir)'; $($w.Cmd)"
    Start-Process powershell -ArgumentList '-NoExit', '-Command', $script
}
Write-Host "Started worker, API and web. API: http://127.0.0.1:8080/readyz  Web: http://127.0.0.1:3000"
