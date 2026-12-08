# Upload source and build

Repository: https://github.com/khoirulzz/nalaro-pics (public; verify visibility before publishing source).
The GitHub workflow has already been committed to main. The project source has not been uploaded.

From Windows PowerShell, after extracting this ZIP, run the following from the extracted project directory (the folder containing `app` and `settings.gradle`). This clones the existing repository, copies the files without overwriting the existing workflow, and pushes the source. Git must be installed, and the account must be authenticated. No force push is used.

```powershell
$source = (Get-Location).Path
$target = Join-Path (Split-Path $source -Parent) "nalaro-pics-github"
git clone https://github.com/khoirulzz/nalaro-pics.git $target
if ($LASTEXITCODE -ne 0) { throw "Clone failed" }
Get-ChildItem -LiteralPath $source -Force | Where-Object { $_.Name -notin @('.git','.github','.gradle','local.properties') } | Copy-Item -Destination $target -Recurse -Force
Set-Location $target
git add .
git commit -m "Add Nalaro Pics 2.0.1 native parity candidate"
if ($LASTEXITCODE -ne 0) { throw "Commit failed" }
git push origin main
if ($LASTEXITCODE -ne 0) { throw "Push failed" }
```

Open https://github.com/khoirulzz/nalaro-pics/actions . A push of the Android source triggers the workflow. If the build succeeds, download the artifact `NalaroPics-2.0.1-debug` from the run summary, unzip it, and test the APK. If compilation fails, review the build logs. This is a debug APK and not a production-signed upgrade; do not uninstall the existing app without backing up your work.
