# Installing Orbit

Orbit is free software under the GNU General Public License, version 3 or later (see `LICENSE`).

## Android

Download `orbit-android.apk` from the latest release and open it. Orbit also updates itself from the releases page.

## Windows

Download `Orbit-Setup.exe` from the latest release and run it. It installs Orbit for all users, adds a Start menu entry, can start Orbit when you sign in, and opens the Windows Firewall for the local network only. Windows may warn that the publisher is unknown because the installer is not code-signed yet: choose **More info → Run anyway**.

`Orbit-windows-x64.zip` is the same program without an installer. Unzip it anywhere and run `Orbit.exe`.

## Linux (Mint, Ubuntu, Debian)

With apt, which also gives you updates through `apt upgrade`:

```sh
# only when the repository is signed (the page below shows the exact lines for the current state)
curl -fsSL https://8mno.github.io/Orbit/orbit.gpg | sudo tee /usr/share/keyrings/orbit.gpg > /dev/null
echo "deb [signed-by=/usr/share/keyrings/orbit.gpg] https://8mno.github.io/Orbit/apt ./" | sudo tee /etc/apt/sources.list.d/orbit.list
sudo apt update && sudo apt install orbit
```

`https://8mno.github.io/Orbit/` shows the exact commands for the current state of the repository. Without a signing key the repository is published unsigned and the source line uses `[trusted=yes]` instead of `signed-by=`.

Or download `orbit-desktop.deb` (`sudo apt install ./orbit-desktop.deb`) or `Orbit-x86_64.AppImage` from the latest release.

## Maintainer notes: the apt repository

Every release rebuilds the repository and force-pushes it to the `gh-pages` branch.

1. In the repository settings, open **Pages** and choose **Deploy from a branch → `gh-pages` → `/ (root)`** (once).
2. To sign the repository (recommended before sharing it), create a key once on your own computer and store it as repository secrets:

```sh
gpg --batch --passphrase '' --quick-generate-key "Orbit Releases <orbit@users.noreply.github.com>" rsa4096 sign never
gpg --armor --export-secret-keys "Orbit Releases" | gh secret set APT_GPG_PRIVATE_KEY --repo 8mno/Orbit
```

If you give the key a passphrase, also set `APT_GPG_PASSPHRASE`. Keep a backup of the private key: if it is lost, users have to install a new key.
