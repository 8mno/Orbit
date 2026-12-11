; Inno Setup script for the Windows installer. Build with:
;   iscc /DAppVersion=0.1.5 packaging\windows\orbit.iss
#ifndef AppVersion
  #define AppVersion "0.1.0"
#endif

[Setup]
AppId={{6F0B6C3E-8A52-4E0F-9C1D-3B7E5A21D4F8}
AppName=Orbit
AppVersion={#AppVersion}
AppPublisher=Orbit
DefaultDirName={autopf}\Orbit
DefaultGroupName=Orbit
DisableProgramGroupPage=yes
OutputDir=..\..\dist-win
OutputBaseFilename=Orbit-Setup
SetupIconFile=orbit.ico
LicenseFile=..\..\LICENSE
UninstallDisplayIcon={app}\Orbit.exe
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
PrivilegesRequired=admin
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
CloseApplications=yes

[Tasks]
Name: "autostart"; Description: "Start Orbit when I sign in to Windows"; GroupDescription: "Options:"
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Options:"; Flags: unchecked

[Files]
Source: "..\..\dist-win\Orbit\Orbit.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "..\..\dist-win\Orbit\orbitd.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "..\..\dist-win\Orbit\orbitctl.exe"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\Orbit"; Filename: "{app}\Orbit.exe"
Name: "{autodesktop}\Orbit"; Filename: "{app}\Orbit.exe"; Tasks: desktopicon

[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueName: "Orbit"; ValueType: string; ValueData: """{app}\Orbit.exe"" --background"; Tasks: autostart; Flags: uninsdeletevalue

[Run]
; Lets the phone reach this PC from the local network on any Wi-Fi profile, and nowhere else.
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Orbit"""; Flags: runhidden
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall add rule name=""Orbit"" dir=in action=allow program=""{app}\orbitd.exe"" profile=any remoteip=localsubnet enable=yes"; Flags: runhidden
Filename: "{app}\Orbit.exe"; Description: "Start Orbit"; Flags: nowait postinstall skipifsilent
; After a silent update the installer opens Orbit again by itself.
Filename: "{app}\Orbit.exe"; Flags: nowait runasoriginaluser; Check: WizardSilent

[UninstallRun]
Filename: "{sys}\taskkill.exe"; Parameters: "/IM orbitd.exe /F"; Flags: runhidden; RunOnceId: "StopOrbitService"
Filename: "{sys}\netsh.exe"; Parameters: "advfirewall firewall delete rule name=""Orbit"""; Flags: runhidden; RunOnceId: "RemoveOrbitFirewallRule"
