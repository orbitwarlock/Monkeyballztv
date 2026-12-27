@echo off
rem Self-contained JDK 17+ Gradle bootstrap. Source is gradle\wrapper\src\.
set APP_HOME=%~dp0
if defined JAVA_HOME (
  set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
) else (
  set "JAVA_EXE=java"
)
"%JAVA_EXE%" "-Dmonkey.projectDir=%APP_HOME%" -cp "%APP_HOME%gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
exit /b %ERRORLEVEL%
