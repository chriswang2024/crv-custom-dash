param(
    [string]$AndroidSdk,
    [string]$JavaHome,
    [string]$BuildToolsVersion = '35.0.0',
    [int]$CompileSdk = 34,
    # Leave out the files in local\assets, to build exactly what the repository contains.
    [switch]$NoLocalAssets
)

$ErrorActionPreference = 'Stop'

if (-not $AndroidSdk) {
    $AndroidSdk = $env:ANDROID_HOME
}
if (-not $AndroidSdk) {
    $AndroidSdk = $env:ANDROID_SDK_ROOT
}
if (-not $AndroidSdk) {
    $AndroidSdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
}
if (-not $JavaHome) {
    $JavaHome = $env:JAVA_HOME
}
if (-not $JavaHome) {
    $JavaHome = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
}

function Invoke-BuildTool {
    param([string]$Tool, [string[]]$ToolArguments)

    & $Tool @ToolArguments
    if ($LASTEXITCODE -ne 0) {
        throw "$(Split-Path $Tool -Leaf) exited with code $LASTEXITCODE."
    }
}

$sdkTools = Join-Path $AndroidSdk "build-tools\$BuildToolsVersion"
$androidJar = Join-Path $AndroidSdk "platforms\android-$CompileSdk\android.jar"
$aapt = Join-Path $sdkTools 'aapt.exe'
$zipalign = Join-Path $sdkTools 'zipalign.exe'
$d8Jar = Join-Path $sdkTools 'lib\d8.jar'
$signerJar = Join-Path $sdkTools 'lib\apksigner.jar'
$java = Join-Path $JavaHome 'bin\java.exe'
$javac = Join-Path $JavaHome 'bin\javac.exe'
$jar = Join-Path $JavaHome 'bin\jar.exe'
$keytool = Join-Path $JavaHome 'bin\keytool.exe'

foreach ($dependency in @($androidJar, $aapt, $zipalign, $d8Jar, $signerJar, $java, $javac, $jar, $keytool)) {
    if (-not (Test-Path -LiteralPath $dependency -PathType Leaf)) {
        throw "Missing build dependency $dependency. Check the Android SDK and JDK paths."
    }
}

$sourceRoot = Join-Path $PSScriptRoot 'src\main'
$manifest = Join-Path $sourceRoot 'AndroidManifest.xml'
$sources = @(Get-ChildItem -LiteralPath (Join-Path $sourceRoot 'java') -Recurse -File -Filter '*.java' |
    ForEach-Object FullName)
if ($sources.Count -eq 0) {
    throw 'No Java source files were found.'
}

$outputRoot = Join-Path $PSScriptRoot 'build'
New-Item -ItemType Directory -Path $outputRoot -Force | Out-Null
$stageName = 'apk-' + [Guid]::NewGuid().ToString('N')
$stage = Join-Path $outputRoot $stageName
$classes = Join-Path $stage 'classes'
New-Item -ItemType Directory -Path $classes | Out-Null

try {
    $classJar = Join-Path $stage 'compiled.jar'
    $unsigned = Join-Path $stage 'unsigned.apk'
    $aligned = Join-Path $stage 'aligned.apk'
    $signed = Join-Path $stage 'signed.apk'
    $testKey = Join-Path $outputRoot 'custom-dash-test.jks'
    $apk = Join-Path $outputRoot 'custom-dash.apk'

    Invoke-BuildTool $javac (@('--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-classpath', $androidJar,
        '-d', $classes) + $sources)
    Invoke-BuildTool $jar @('cf', $classJar, '-C', $classes, '.')
    Invoke-BuildTool $java @('-cp', $d8Jar, 'com.android.tools.r8.D8', '--min-api', '17', '--lib', $androidJar,
        '--output', $stage, $classJar)
    $aaptArguments = @('package', '-f', '-M', $manifest, '-I', $androidJar)
    $resourceRoot = Join-Path $sourceRoot 'res'
    if (Test-Path -LiteralPath $resourceRoot -PathType Container) {
        $aaptArguments += @('-S', $resourceRoot)
    }
    $assetRoot = Join-Path $sourceRoot 'assets'
    if (Test-Path -LiteralPath $assetRoot -PathType Container) {
        $aaptArguments += @('-A', $assetRoot)
    }
    # Private extras, such as a personal font, kept out of the repository (see .gitignore).
    $localAssetRoot = Join-Path $PSScriptRoot 'local\assets'
    if (-not $NoLocalAssets -and (Test-Path -LiteralPath $localAssetRoot -PathType Container)) {
        $aaptArguments += @('-A', $localAssetRoot)
    }
    Invoke-BuildTool $aapt ($aaptArguments + @('-F', $unsigned))
    Invoke-BuildTool $jar @('uf', $unsigned, '-C', $stage, 'classes.dex')
    Invoke-BuildTool $zipalign @('-f', '4', $unsigned, $aligned)

    # Keep the development key so subsequent builds can update this APK on the head unit.
    if (-not (Test-Path -LiteralPath $testKey -PathType Leaf)) {
        $newKey = Join-Path $stage 'new-test-key.jks'
        Invoke-BuildTool $keytool @('-genkeypair', '-noprompt', '-keystore', $newKey, '-storetype', 'JKS',
            '-alias', 'custom-dash-test', '-storepass', 'android', '-keypass', 'android',
            '-dname', 'CN=Custom Dash Test', '-keyalg', 'RSA', '-keysize', '2048',
            '-sigalg', 'SHA256withRSA', '-validity', '10000')
        try {
            [IO.File]::Move($newKey, $testKey)
        } catch [IO.IOException] {
            if (-not (Test-Path -LiteralPath $testKey -PathType Leaf)) {
                throw
            }
        }
    }

    Invoke-BuildTool $java @('-jar', $signerJar, 'sign', '--ks', $testKey, '--ks-key-alias', 'custom-dash-test',
        '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--min-sdk-version', '17',
        '--v1-signing-enabled', 'true', '--v2-signing-enabled', 'false', '--v3-signing-enabled', 'false',
        '--v4-signing-enabled', 'false', '--out', $signed, $aligned)
    Invoke-BuildTool $java @('-jar', $signerJar, 'verify', '--min-sdk-version', '17', $signed)
    Copy-Item -LiteralPath $signed -Destination $apk -Force
    Write-Output $apk
} finally {
    $resolvedOutput = (Resolve-Path -LiteralPath $outputRoot).ProviderPath
    $resolvedStage = (Resolve-Path -LiteralPath $stage).ProviderPath
    if ($resolvedStage -eq (Join-Path $resolvedOutput $stageName) -and
            $resolvedOutput -eq (Join-Path $PSScriptRoot 'build')) {
        Remove-Item -LiteralPath $resolvedStage -Recurse -Force
    }
}
