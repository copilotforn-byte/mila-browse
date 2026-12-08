@echo off
setlocal
set ROOT=%~dp0
for /f "tokens=2 delims=-" %%V in ('findstr /b distributionUrl "%ROOT%gradle\wrapper\gradle-wrapper.properties"') do set DIST=%%V
set DIST=%DIST:-bin.zip=%
set BASE=%USERPROFILE%\.gradle\mila-wrapper
set GRADLE=%BASE%\gradle-%DIST%\bin\gradle.bat
if not exist "%GRADLE%" (
  if not exist "%BASE%" mkdir "%BASE%"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$u='https://services.gradle.org/distributions/gradle-%DIST%-bin.zip'; $z='%BASE%\gradle-%DIST%-bin.zip'; Invoke-WebRequest $u -OutFile $z; Expand-Archive -Force $z '%BASE%'"
)
call "%GRADLE%" -p "%ROOT%" %*
endlocal
