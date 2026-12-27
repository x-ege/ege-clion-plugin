param([Parameter(Mandatory=$true)][string]$PluginZip,[Parameter(Mandatory=$true)][string]$PluginSha)
$ErrorActionPreference='Stop'
if(!$env:GITHUB_ACTIONS -or !$env:RUNNER_TEMP){throw 'Disposable hosted runner required'}
$out=Join-Path $pwd 'qa-evidence'
New-Item -ItemType Directory $out -Force | Out-Null
$root=Join-Path $env:RUNNER_TEMP 'clion-263'
New-Item -ItemType Directory $root -Force | Out-Null
$javac=Join-Path $env:JAVA_HOME 'bin\javac.exe'
$jar=Join-Path $env:JAVA_HOME 'bin\jar.exe'
$java=Join-Path $env:JAVA_HOME 'bin\java.exe'
$classes=Join-Path $root 'qa-classes'
New-Item -ItemType Directory $classes -Force | Out-Null
& $javac --release 17 -encoding UTF-8 -d $classes qa/ClionWizardProbe.java
if($LASTEXITCODE){throw 'Java UI test harness compile failed'}
& $java -cp $classes ClionWizardProbe
if($LASTEXITCODE){throw 'Exact negative telemetry label self-test failed'}
$manifest=Join-Path $root 'MANIFEST.MF'
"Premain-Class: ClionWizardProbe`r`n" | Set-Content -Encoding ascii $manifest
$agent=Join-Path $root 'probe.jar'
& $jar cfm $agent $manifest -C $classes .
if($LASTEXITCODE){throw 'Java UI test harness package failed'}

$archive=Join-Path $root 'CLion-2026.3.2.1.win.zip'
$url='https://download.jetbrains.com/cpp/CLion-2026.3.2.1.win.zip'
curl.exe --fail --location --silent --show-error --max-time 300 $url -o $archive
if($LASTEXITCODE -ne 0){throw 'Official ZIP download failed'}
$hash=(Get-FileHash -Algorithm SHA256 $archive).Hash.ToLowerInvariant()
if($hash -ne 'f0d8f30e864c7a1931140f37033d5cbaacef6978b405ed32da8de127a432acec'){throw 'Official SHA-256 mismatch'}
"Official ZIP SHA256=$hash" | Set-Content "$out/first-run.txt"
$install=Join-Path $root 'install'
7z x -y "-o$install" $archive | Out-Null
if($LASTEXITCODE -ne 0){throw 'Extraction failed'}
Remove-Item -LiteralPath $archive
$exe=(Get-ChildItem -LiteralPath $install -Recurse -File -Filter clion64.exe | Select-Object -First 1).FullName
if(!$exe){throw 'CLion executable absent'}
$ideHome=Split-Path -Parent (Split-Path -Parent $exe)
$info=Get-Content (Join-Path $ideHome 'product-info.json') -Raw|ConvertFrom-Json
if($info.buildNumber -ne '263.9005.122'){throw 'Unexpected IDE build'}
"IDE=$($info.version) build=$($info.buildNumber)" | Add-Content "$out/first-run.txt"
# Isolated profile. No credentials, license import, EULA/consent settings, telemetry
# suppression overrides. Java accepts only owner-approved exact v2.0 agreement and declines optional telemetry; no license or account actions.
$sandboxProfile=Join-Path $root 'profile'
New-Item -ItemType Directory $sandboxProfile -Force | Out-Null
$propertyFile=Join-Path $sandboxProfile 'idea.properties'
$config=($sandboxProfile+'\config').Replace('\','/')
$system=($sandboxProfile+'\system').Replace('\','/')
$plugins=($sandboxProfile+'\plugins').Replace('\','/')
$logs=($sandboxProfile+'\logs').Replace('\','/')
@("idea.config.path=$config","idea.system.path=$system","idea.plugins.path=$plugins","idea.log.path=$logs") | Set-Content -Encoding ascii $propertyFile
$env:CLION_PROPERTIES=$propertyFile
$zip=(Resolve-Path -LiteralPath $PluginZip).Path
if((Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash.ToLowerInvariant() -ne $PluginSha){throw 'Exact plugin ZIP SHA mismatch'}
"Plugin ZIP SHA256=$PluginSha" | Add-Content "$out/first-run.txt"
New-Item -ItemType Directory $plugins -Force | Out-Null
Expand-Archive -LiteralPath $zip -DestinationPath $plugins
$vmoptions=Join-Path $sandboxProfile 'clion.vmoptions'
$default=Join-Path (Split-Path -Parent $exe) 'clion64.exe.vmoptions'
if(!(Test-Path $default)){throw 'CLion default VM options absent'}
Copy-Item -LiteralPath $default -Destination $vmoptions
$project=Join-Path $root 'projects'
New-Item -ItemType Directory $project -Force | Out-Null
@("-javaagent:$agent","-Dxege.qa.out=$out","-Dxege.qa.project=$project") | Add-Content -Encoding utf8 $vmoptions
$env:CLION_VM_OPTIONS=$vmoptions

Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type -TypeDefinition @'
using System; using System.Runtime.InteropServices; using System.Collections.Generic; using System.Text;
public static class ClionObservation {
 public delegate bool Callback(IntPtr h,IntPtr p);
 [DllImport("user32.dll")] static extern bool EnumWindows(Callback fn,IntPtr p);
 [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
 [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h,out uint p);
 [DllImport("user32.dll",CharSet=CharSet.Unicode)] static extern int GetWindowText(IntPtr h,StringBuilder b,int n);
 [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h,uint m,IntPtr w,IntPtr l);
 [DllImport("user32.dll",CharSet=CharSet.Unicode)] static extern int GetClassName(IntPtr h,StringBuilder b,int n);
 public static string[] Find(uint pid) {
  var r=new List<string>();EnumWindows((h,p)=>{uint actual;GetWindowThreadProcessId(h,out actual);if(actual!=pid||!IsWindowVisible(h))return true;var t=new StringBuilder(1024);var c=new StringBuilder(256);GetWindowText(h,t,t.Capacity);GetClassName(h,c,c.Capacity);r.Add(h.ToInt64()+" "+c+" "+t);return true;},IntPtr.Zero);return r.ToArray();
 }
}
'@
$p=$null
try {
  $p=Start-Process -FilePath $exe -PassThru
  $deadline=[DateTime]::UtcNow.AddSeconds(990)
  $last=''
  $completed=@{}
  $modePaths=@{}
  foreach($mode in @('prebuilt','source')){
    $modePaths[$mode]=Join-Path $project ('xege GUI '+[char]0x6D4B+[char]0x8BD5+' '+$mode)
  }
  while([DateTime]::UtcNow -lt $deadline -and !$p.HasExited){
    $w=@([ClionObservation]::Find($p.Id))
    $state=$w -join '; '
    if($state -ne $last){
      "$(Get-Date -Format o) visible IDE windows: $state" | Add-Content "$out/first-run.txt"
      $last=$state
    }
    if($w.Count -gt 0){
      $bounds=[Windows.Forms.Screen]::PrimaryScreen.Bounds
      if($state -match 'Licenses|License Activation|Privacy Policy|JetBrains Account|Activate|Trial'){
        "Explicit first-run boundary observed: $state" | Add-Content "$out/first-run.txt"
        break
      }
    }
    foreach($mode in @('prebuilt','source')){
      if($completed.ContainsKey($mode)){continue}
      $modeOut=Join-Path $out $mode
      $resultPath=Join-Path $modeOut 'ui-result.txt'
      if(!(Test-Path -LiteralPath $resultPath)){continue}
      $result=(Get-Content -LiteralPath $resultPath -Raw).Trim()
      if($result -ne 'BUILD_RUN_REQUESTED'){continue}
      # Only accept the actual visible GUI process located in this mode's
      # disposable project directory. No synthetic process injection.
      $prefix=$modePaths[$mode]+[IO.Path]::DirectorySeparatorChar
      $native=Get-Process -Name 'ege-demo' -ErrorAction SilentlyContinue | Where-Object { $_.Path -and $_.Path.StartsWith($prefix,[StringComparison]::OrdinalIgnoreCase) } | Select-Object -First 1
      if(!$native){continue}
      $owned=@([ClionObservation]::Find($native.Id)) | Where-Object {$_ -match 'Easy Graphics Engine'}
      if(!$owned){continue}
      $bounds=[Windows.Forms.Screen]::PrimaryScreen.Bounds
      $bitmap=[Drawing.Bitmap]::new($bounds.Width,$bounds.Height)
      $graphics=[Drawing.Graphics]::FromImage($bitmap)
      $graphics.CopyFromScreen($bounds.Location,[Drawing.Point]::Empty,$bounds.Size)
      $graphics.Dispose()
      $bitmap.Save((Join-Path $modeOut 'native-ege-window.png'),[Drawing.Imaging.ImageFormat]::Png)
      $bitmap.Dispose()
      $handle=[IntPtr]([long](($owned[0] -split ' ')[0]))
      [void][ClionObservation]::PostMessage($handle,0x100,[IntPtr]32,[IntPtr]1)
      [void][ClionObservation]::PostMessage($handle,0x102,[IntPtr]32,[IntPtr]1)
      [void][ClionObservation]::PostMessage($handle,0x101,[IntPtr]32,[IntPtr]0xC0000001)
      if(!$native.WaitForExit(5000)){[void][ClionObservation]::PostMessage($handle,0x10,[IntPtr]::Zero,[IntPtr]::Zero)}
      if(!$native.WaitForExit(5000) -or $native.ExitCode -ne 0){throw "Owned EGE window did not exit normally: $mode"}
      "PASS $mode actual CLion wizard, automatic native MSVC CMake linking, IDE build/run, owned EGE HWND and normal exit" | Add-Content "$out/first-run.txt"
      $completed[$mode]=$true
      'native exit code 0' | Set-Content -LiteralPath (Join-Path $modeOut 'native-closed.ok')
    }
    if(Test-Path "$out/overall-result.txt"){break}
    Start-Sleep -Seconds 2
    $p.Refresh()
  }
  Get-Content "$out/first-run.txt"
  if($completed.Count -ne 2 -or !(Test-Path "$out/overall-result.txt") -or (Get-Content "$out/overall-result.txt" -Raw).Trim() -ne 'BOTH_MODES_COMPLETE'){
    throw 'Both actual wizard modes not established; inspect evidence without bypassing consent or license'
  }
} finally {
  if($p -and !$p.HasExited){[void]$p.CloseMainWindow();if(!$p.WaitForExit(5000)){$p.Kill();[void]$p.WaitForExit(5000)}}
  # IDE profile belongs only to the QA runner. Export bounded sanitized startup markers,
  # not full logs/config or license information.
  if(Test-Path "$logs/idea.log"){
    Select-String -LiteralPath "$logs/idea.log" -Pattern 'IDE STARTED|Splash|Welcome Frame|Startup|PluginManager|Exception' | Select-Object -Last 30 | ForEach-Object {$_.Line} | Where-Object {$_ -notmatch '(?i)token|password|license|activation|account|secret'} | Set-Content "$out/startup-markers.txt"
  }
}
