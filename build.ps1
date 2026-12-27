param(
    [string]$AndroidSdk,
    [string]$JavaHome,
    [string]$BuildToolsVersion = '35.0.0',
    [int]$CompileSdk = 34,
    [ValidateSet('beta', 'civic-alpha')]
    [string]$Channel,
    # Leave out the files in local/assets, to build exactly what the repository contains.
    [switch]$NoLocalAssets
)

$ErrorActionPreference = 'Stop'
$windowsHost = $PSVersionTable.PSEdition -eq 'Desktop' -or $IsWindows
$executableSuffix = if ($windowsHost) { '.exe' } else { '' }

if (-not $AndroidSdk) {
    $AndroidSdk = $env:ANDROID_HOME
}
if (-not $AndroidSdk) {
    $AndroidSdk = $env:ANDROID_SDK_ROOT
}
if (-not $AndroidSdk) {
    if ($windowsHost) {
        $AndroidSdk = Join-Path $env:LOCALAPPDATA 'Android/Sdk'
    } elseif ($IsMacOS) {
        $AndroidSdk = Join-Path $HOME 'Library/Android/sdk'
    } else {
        throw 'Set ANDROID_HOME or pass -AndroidSdk with the Android SDK path.'
    }
}
if (-not $JavaHome) {
    $JavaHome = $env:JAVA_HOME
}
if (-not $JavaHome) {
    if ($windowsHost) {
        $JavaHome = Join-Path $env:ProgramFiles 'Android/Android Studio/jbr'
    } elseif ($IsMacOS) {
        $JavaHome = '/Applications/Android Studio.app/Contents/jbr/Contents/Home'
    } else {
        throw 'Set JAVA_HOME or pass -JavaHome with the JDK path.'
    }
}

function Invoke-BuildTool {
    param([string]$Tool, [string[]]$ToolArguments)

    & $Tool @ToolArguments
    if ($LASTEXITCODE -ne 0) {
        throw "$(Split-Path $Tool -Leaf) exited with code $LASTEXITCODE."
    }
}

$sdkTools = Join-Path $AndroidSdk "build-tools/$BuildToolsVersion"
$androidJar = Join-Path $AndroidSdk "platforms/android-$CompileSdk/android.jar"
$aapt = Join-Path $sdkTools "aapt$executableSuffix"
$zipalign = Join-Path $sdkTools "zipalign$executableSuffix"
$d8Jar = Join-Path $sdkTools 'lib/d8.jar'
$signerJar = Join-Path $sdkTools 'lib/apksigner.jar'
$java = Join-Path $JavaHome "bin/java$executableSuffix"
$javac = Join-Path $JavaHome "bin/javac$executableSuffix"
$jar = Join-Path $JavaHome "bin/jar$executableSuffix"
$keytool = Join-Path $JavaHome "bin/keytool$executableSuffix"

foreach ($dependency in @($androidJar, $aapt, $zipalign, $d8Jar, $signerJar, $java, $javac, $jar, $keytool)) {
    if (-not (Test-Path -LiteralPath $dependency -PathType Leaf)) {
        throw "Missing build dependency $dependency. Check the Android SDK and JDK paths."
    }
}

$sourceRoot = Join-Path $PSScriptRoot 'src/main'
$manifest = Join-Path $sourceRoot 'AndroidManifest.xml'
$sources = @(Get-ChildItem -LiteralPath (Join-Path $sourceRoot 'java') -Recurse -File -Filter '*.java' |
    ForEach-Object FullName)
if ($sources.Count -eq 0) {
    throw 'No Java source files were found.'
}

$outputRoot = Join-Path $PSScriptRoot 'build'
New-Item -ItemType Directory -Path $outputRoot -Force | Out-Null

# Each commit raises the version, which is how the app recognizes a newer release.
$versionCode = 1
if ((Test-Path -LiteralPath (Join-Path $PSScriptRoot '.git')) -and (Get-Command git -ErrorAction SilentlyContinue)) {
    $commits = & git -C $PSScriptRoot rev-list --count HEAD
    if ($LASTEXITCODE -eq 0) { $versionCode = [int]$commits }
    if (-not $Channel -and ((& git -C $PSScriptRoot branch --show-current) -eq 'civic-alpha')) {
        $Channel = 'civic-alpha'
    }
}
$versionName = "0.1.$versionCode"
if ($Channel -eq 'civic-alpha') { $versionName += '-civic-alpha' }

# Conscrypt gives Android 4.2 the encryption that GitHub requires. It is downloaded once and checked.
$conscryptVersion = '2.5.3'
$conscryptHash = '551ae4e301c571760d1791e647db6ed1dcb10d34dcae7aa12b67f220f2ce98d1'
$conscrypt = Join-Path $outputRoot "conscrypt-android-$conscryptVersion.aar"
if (-not (Test-Path -LiteralPath $conscrypt -PathType Leaf)) {
    if ($PSVersionTable.PSEdition -eq 'Desktop') {
        [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    }
    Invoke-WebRequest -UseBasicParsing -OutFile $conscrypt -Uri ('https://repo1.maven.org/maven2/org/conscrypt/' +
        "conscrypt-android/$conscryptVersion/conscrypt-android-$conscryptVersion.aar")
}
if ((Get-FileHash -LiteralPath $conscrypt -Algorithm SHA256).Hash -ne $conscryptHash) {
    Remove-Item -LiteralPath $conscrypt
    throw 'The Conscrypt download did not match its expected checksum. Run the build again.'
}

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

    $conscryptJar = Join-Path $stage 'conscrypt.jar'
    $native = Join-Path $stage 'native'
    $nativeFolder = Join-Path $native 'lib/armeabi-v7a'
    New-Item -ItemType Directory -Path $nativeFolder | Out-Null
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::OpenRead($conscrypt)
    try {
        [IO.Compression.ZipFileExtensions]::ExtractToFile($archive.GetEntry('classes.jar'), $conscryptJar)
        [IO.Compression.ZipFileExtensions]::ExtractToFile($archive.GetEntry('jni/armeabi-v7a/libconscrypt_jni.so'),
            (Join-Path $nativeFolder 'libconscrypt_jni.so'))
    } finally {
        $archive.Dispose()
    }

    # Keep the signing key so subsequent builds can update this APK on the head unit.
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
    $signArguments = @('-jar', $signerJar, 'sign', '--ks', $testKey, '--ks-key-alias', 'custom-dash-test',
        '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--min-sdk-version', '17',
        '--v1-signing-enabled', 'true', '--v2-signing-enabled', 'false', '--v3-signing-enabled', 'false',
        '--v4-signing-enabled', 'false')

    # The range reader is a second app that Dashi carries as an asset and can install. It only answers a Dashi
    # signed with the same key, so it is built and signed here.
    $readerRoot = Join-Path $PSScriptRoot 'src/reader'
    $readerStage = Join-Path $stage 'reader'
    $readerClasses = Join-Path $readerStage 'classes'
    $readerAssets = Join-Path $stage 'reader-assets'
    $readerAsset = Join-Path $readerAssets 'range/reader.apk'
    New-Item -ItemType Directory -Path $readerClasses, (Split-Path $readerAsset) | Out-Null
    $readerSources = @(Get-ChildItem -LiteralPath (Join-Path $readerRoot 'java') -Recurse -File -Filter '*.java' |
        ForEach-Object FullName)
    $readerJar = Join-Path $readerStage 'compiled.jar'
    $readerUnsigned = Join-Path $readerStage 'unsigned.apk'
    $readerAligned = Join-Path $readerStage 'aligned.apk'
    Invoke-BuildTool $javac (@('--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-classpath', $androidJar,
        '-d', $readerClasses) + $readerSources)
    Invoke-BuildTool $jar @('cf', $readerJar, '-C', $readerClasses, '.')
    Invoke-BuildTool $java @('-cp', $d8Jar, 'com.android.tools.r8.D8', '--min-api', '17', '--lib', $androidJar,
        '--output', $readerStage, $readerJar)
    Invoke-BuildTool $aapt @('package', '-f', '-M', (Join-Path $readerRoot 'AndroidManifest.xml'), '-I', $androidJar,
        '-F', $readerUnsigned)
    Invoke-BuildTool $jar @('uf', $readerUnsigned, '-C', $readerStage, 'classes.dex')
    Invoke-BuildTool $zipalign @('-f', '4', $readerUnsigned, $readerAligned)
    Invoke-BuildTool $java ($signArguments + @('--out', $readerAsset, $readerAligned))

    $classPath = $androidJar + [IO.Path]::PathSeparator + $conscryptJar
    Invoke-BuildTool $javac (@('--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-classpath', $classPath,
        '-d', $classes) + $sources)
    Invoke-BuildTool $jar @('cf', $classJar, '-C', $classes, '.')
    Invoke-BuildTool $java @('-cp', $d8Jar, 'com.android.tools.r8.D8', '--min-api', '17', '--lib', $androidJar,
        '--output', $stage, $classJar, $conscryptJar)
    $aaptArguments = @('package', '-f', '-M', $manifest, '-I', $androidJar, '--replace-version',
        '--version-code', $versionCode, '--version-name', $versionName)
    $resourceRoot = Join-Path $sourceRoot 'res'
    if (Test-Path -LiteralPath $resourceRoot -PathType Container) {
        $aaptArguments += @('-S', $resourceRoot)
    }
    $assetRoot = Join-Path $sourceRoot 'assets'
    if (Test-Path -LiteralPath $assetRoot -PathType Container) {
        $aaptArguments += @('-A', $assetRoot)
    }
    $aaptArguments += @('-A', $readerAssets)
    # Private extras, such as a personal font, kept out of the repository (see .gitignore).
    $localAssetRoot = Join-Path $PSScriptRoot 'local/assets'
    if (-not $NoLocalAssets -and (Test-Path -LiteralPath $localAssetRoot -PathType Container)) {
        $aaptArguments += @('-A', $localAssetRoot)
    }
    Invoke-BuildTool $aapt ($aaptArguments + @('-F', $unsigned))
    Invoke-BuildTool $jar @('uf', $unsigned, '-C', $stage, 'classes.dex', '-C', $native, 'lib')
    Invoke-BuildTool $zipalign @('-f', '4', $unsigned, $aligned)

    Invoke-BuildTool $java ($signArguments + @('--out', $signed, $aligned))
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
