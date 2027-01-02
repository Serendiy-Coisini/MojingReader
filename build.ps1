$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$env:Path="$env:JAVA_HOME/bin;$env:ANDROID_HOME/build-tools/37.0.0;$env:Path"
$android="$env:ANDROID_HOME/platforms/android-37.0/android.jar"
function Invoke-Checked { $exe,$params=$args; & $exe @params; if ($LASTEXITCODE){throw $exe} }
$deps=@{
 "com/squareup/okhttp3/okhttp/4.12.0/okhttp-4.12.0.jar"="B1050081B14BB7A3A7E55A4D3EF01B5DCFABC453B4573A4FC019767191D5F4E0"
 "com/squareup/okio/okio-jvm/3.6.0/okio-jvm-3.6.0.jar"="67543F0736FC422AE927ED0E504B98BC5E269FDA0D3500579337CB713DA28412"
 "org/jetbrains/kotlin/kotlin-stdlib/2.2.20/kotlin-stdlib-2.2.20.jar"="8836CCFFD3585FADDA9901244B20D42901D2F3CD581058D8434E2FFABCF3A3E7"
}
New-Item -Type Directory build -Force | Out-Null
$extra=foreach($path in ($deps.Keys|Sort-Object)){
 $jar="build/$(Split-Path $path -Leaf)"
 if(!(Test-Path $jar)){Invoke-WebRequest "https://repo.maven.apache.org/maven2/$path" -OutFile $jar}
 if((Get-FileHash $jar).Hash -ne $deps[$path]){throw "Unexpected $jar"}
 $jar
}
$work="build/run-$([guid]::NewGuid().ToString('N'))"
New-Item -Type Directory "$work/classes","$work/dex","$work/gen" |Out-Null
if(!(Test-Path build/jsoup.jar)){Invoke-WebRequest 'https://repo.maven.apache.org/maven2/org/jsoup/jsoup/1.16.2/jsoup-1.16.2.jar' -OutFile build/jsoup.jar}
if((Get-FileHash build/jsoup.jar).Hash -ne 'A73A1EB5D02B51490547C46485E30F4F14E68AF3624840B57ABE8C4580A00B83'){throw 'jsoup digest'}
Invoke-Checked aapt2 compile --dir res -o "$work/res.zip"
Invoke-Checked aapt2 link -o "$work/raw.apk" -I $android --manifest AndroidManifest.xml --java "$work/gen" -A assets "$work/res.zip"
$files=Get-ChildItem src,"$work/gen" -Filter '*.java' -Recurse|ForEach-Object FullName
Invoke-Checked javac -encoding UTF-8 --release 11 -classpath "$android;build/jsoup.jar;$($extra -join ';')" -d "$work/classes" @files
Invoke-Checked jar cf "$work/lite.jar" -C "$work/classes" .
Invoke-Checked d8.bat --release --min-api 30 --lib $android --output "$work/dex" "$work/lite.jar" build/jsoup.jar @extra
Invoke-Checked jar uf "$work/raw.apk" -C "$work/dex" .
Invoke-Checked zipalign -f 4 "$work/raw.apk" build/lite-unsigned.apk
