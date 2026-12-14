<div align="center">

<a href="https://github.com/m4hdisa/Bridge-Android/releases/latest"><img src="docs/hero.png" alt="Bridge for Android: a free VPN. Free WARP in 12 countries, Firefox VPN, an SNI finder and your own V2Ray / Xray configs"></a>

# Bridge for Android: free VPN

**Free WARP in 12 countries and Firefox VPN, with no config to find. And a V2Ray / Xray / sing-box client for your own servers. Made to get through heavy internet filtering, such as Iran's.**

[![Download the APK](https://img.shields.io/badge/Download-APK-16a34a?style=for-the-badge&logo=android&logoColor=white)](https://github.com/m4hdisa/Bridge-Android/releases/latest)
[![Bridge for Windows](https://img.shields.io/badge/Also_on-Windows-2563eb?style=for-the-badge&logo=data:image/svg%2bxml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCI+PHBhdGggZmlsbD0id2hpdGUiIGQ9Ik0yIDQuNWw4LjUtMS4ydjguMkgyek0xMS41IDMuMkwyMiAxLjh2OS43SDExLjV6TTIgMTIuNWg4LjV2OC4yTDIgMTkuNXpNMTEuNSAxMi41SDIydjkuN2wtMTAuNS0xLjR6Ii8+PC9zdmc+)](https://github.com/m4hdisa/Bridge-app)
[![Star Bridge on GitHub](https://img.shields.io/github/stars/m4hdisa/Bridge-Android?style=for-the-badge&logo=github&label=Star&color=f5b301)](https://github.com/m4hdisa/Bridge-Android/stargazers)

[![Version](https://img.shields.io/github/v/release/m4hdisa/Bridge-Android?label=version&color=16a34a)](https://github.com/m4hdisa/Bridge-Android/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/m4hdisa/Bridge-Android/total?label=downloads&color=64748b)](https://github.com/m4hdisa/Bridge-Android/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/m4hdisa/Bridge-Android/build.yml?branch=main&label=build)](https://github.com/m4hdisa/Bridge-Android/actions/workflows/build.yml)
[![License](https://img.shields.io/github/license/m4hdisa/Bridge-Android?color=64748b)](LICENSE)
[![Telegram](https://img.shields.io/badge/Telegram-Bridge__solution-229ED9?logo=telegram&logoColor=white)](https://t.me/Bridge_solution)

**English** · [فارسی](README.fa.md)

⭐ **If Bridge gets you online, star it.** Stars help other people looking for a free VPN find it.

</div>

## Download

Get the APK from the [**latest release**](https://github.com/m4hdisa/Bridge-Android/releases/latest):

| Your phone | File |
|---|---|
| **Almost every phone** | `Bridge-x.y.z-arm64-v8a.apk` |
| Older, 32-bit phones | `Bridge-x.y.z-armeabi-v7a.apk` |
| Emulators and x86 devices | `Bridge-x.y.z-x86_64.apk` |

Open the file and let Android install it. Install over an older version to update; your servers and settings are kept. After that, Bridge tells you when a new version is out and installs it when you say so.

Needs **Android 7** or newer. Free WARP needs **Android 10** or newer.

## What Bridge is

Bridge is a **free, open-source VPN app** for people whose internet is filtered. You don't need to buy a server or hunt for configs: open it, pick **Free WARP** or **Firefox VPN**, and press Connect. When you do have servers of your own, Bridge is also a full **V2Ray / Xray / sing-box client** for VLESS, VMess, Trojan, Shadowsocks, Hysteria2 and TUIC links and subscriptions.

It is the Android version of [Bridge for Windows](https://github.com/m4hdisa/Bridge-app), in the same style, in **English and Persian**.

| You want to… | Use | Cost |
|---|---|---|
| Just get online, no setup | **Free WARP** (Cloudflare) | Free, no account |
| Leave from another country, so sites that block your country open | **Free WARP + Psiphon**: 12 countries | Free, no account |
| Leave from Germany without losing speed | **Free WARP, Germany at full speed** | Free, no account |
| Another free way in when WARP is blocked | **Firefox VPN**: Mozilla's proxies | Free Mozilla account |
| Use servers you already have | **Your own configs**: VLESS, VMess, Trojan, Shadowsocks, Hysteria2, TUIC | Your server |
| Send only some apps (a browser, Telegram) through the VPN | **Per-App** mode | Free |

## Screenshots

| Connected, with the route on a map | Free WARP locations | Server name (SNI) finder |
|---|---|---|
| ![Bridge dashboard, connected through Free WARP with an exit in Germany](docs/home.png) | ![Free WARP: Fastest, Iran, Germany at full speed, or one of 12 countries through Psiphon](docs/warp-locations.png) | ![The server name page scanning for names that get through](docs/sni.png) |
| **Firefox VPN accounts and locations** | **Your own servers and subscriptions** | **In Persian** |
| ![Firefox VPN: Mozilla accounts with the data left, and locations with pings](docs/firefox.png) | ![Servers page: a subscription with its traffic, days left and configs by ping](docs/servers.png) | ![Bridge dashboard in Persian](docs/home-fa.png) |

<sub>The accounts, servers and addresses in the pictures are made up.</sub>

## At a glance

> [!TIP]
> **No server? Start here.** Open **Servers**, tap **Free WARP**, pick a location, then press **Connect** on the Dashboard. That's all.

- **Free WARP:** Cloudflare WARP with no config, no subscription and no account to make. [More below](#free-warp-no-config-needed).
- **SNI finder:** finds the server names your network lets through, and moves on by itself when the firewall learns one. [More below](#the-server-name-sni).
- **Firefox VPN:** Mozilla's free proxies, with a free Mozilla account. [More below](#firefox-vpn-mozillas-free-proxies).
- **Your own servers** on [sing-box](https://github.com/SagerNet/sing-box) or [Xray-core](https://github.com/XTLS/Xray-core), with subscriptions and QR codes.
- **Iranian sites skip the VPN**, so banks and local apps keep working.
- **One screen that says it all:** where your traffic leaves on a map, with the exit IP, live ping, speed and traffic used.

News and updates: [**t.me/Bridge_solution**](https://t.me/Bridge_solution)

---

## Free WARP: no config needed

Bridge connects to **Cloudflare WARP** through the [Aether](https://github.com/CluvexStudio/Aether) core. It **tries several ways through your network at once** and keeps the first one that works. The first connect can take up to a minute. Sites see a Cloudflare address, and a few of them ask for a captcha.

| Location | What it does | Speed |
|---|---|---|
| **Fastest** *(default)* | Every fast way at once, keeps the first that works. From Iran the exit is usually registered in Iran: **filtering is bypassed**, but sites that block Iranian users may refuse. | Fastest |
| **Iran** | WARP only. | Fastest |
| **Germany, full speed** | Only the start of the connection goes through Psiphon in Germany; then the tunnel moves to your own internet, so it runs at full speed while the exit stays there. Needs UDP (HTTP/3), and connecting can take up to three minutes. | Fast |
| **Any country** | **WARP + Psiphon**, with whatever exit Psiphon has. | Slower |
| **A country** (12 to choose from) | **WARP + Psiphon** with an exit in Germany, the Netherlands, the United Kingdom, France, Sweden, Finland, Switzerland, Austria, Canada, the United States, Japan or Singapore. | Slower |

If a location outside Iran doesn't connect on your network at the time, Bridge **connects with Fastest instead**, so you are never left offline. Through Psiphon, connecting takes up to a minute and a half longer, calls and games that use UDP may not work, and your traffic passes through the Psiphon network.

<details>
<summary><b>The ways Bridge tries</b></summary>

| Way | Runs over | Good for |
|---|---|---|
| **MASQUE over HTTP/3** | UDP (QUIC) | The fastest. Some networks block UDP. |
| **MASQUE over HTTP/2** | TCP | Networks that block QUIC / UDP. |
| **HTTP/2 + fragment** | TCP, split TLS handshake | Networks that reset the handshake, some home internet. |
| **HTTP/2 over IPv6** | TCP over IPv6 | Networks that filter Cloudflare's IPv4 addresses. |

**Can't make a WARP account?** When Cloudflare's sign-up is blocked, Bridge tries again with a split handshake, then connects with a starter account from its [daily list](https://github.com/m4hdisa/Bridge-configs) and makes your own account through it.

</details>

### The server name (SNI)

Iran's firewall lets a WARP tunnel connect and then cuts it when the tunnel shows a server name it has learned. So Bridge shows another site's name, and when the firewall learns that one too, it **moves to the next by itself**.

Open **Servers → Free WARP → Server name (SNI)** to see and change it:

- **Automatic** (recommended): Bridge uses a name that works on your network.
- **Scan for names:** checks more than a hundred names in real tunnels on your own network and keeps the clean ones. It takes up to 8 minutes; you can stop it at any time.
- **Pick one**, or **test a name of your own**. If the one you picked is cut, Bridge still moves on by itself.

The names come from a [public list](https://github.com/m4hdisa/Bridge-sni) that Windows and Android share, so new ones reach you without a new version.

> [!NOTE]
> If no name gets through, the firewall is blocking WARP itself. Try another network (mobile data instead of home internet, for example), Firefox VPN, or a server of your own.

---

## Firefox VPN: Mozilla's free proxies

Another free way in, for when WARP doesn't get through. On **Servers** tap **Firefox VPN**, then **Add account**, and sign in with a **Mozilla account** (free at accounts.firefox.com). If Mozilla asks for a code from your email, a two-step code or the characters in a picture, Bridge shows it.

- **Data:** each account has its own **monthly allowance**; the box shows what's left and when it resets. Add more accounts and Bridge moves on to the next when one runs out, or tap one to use it.
- **Location:** Recommended (Mozilla picks), or a country of your choice. **Test ping** measures them all, even before you connect.
- **From Iran:** Mozilla refuses Iranian addresses, so the connection goes through a shared relay first.

It runs through the core of [Arman VPN](https://github.com/armanlife/arman-vpn-client) (GPL-3.0), unmodified. Your password goes only to Mozilla. Bridge and Arman VPN are **not made, owned, sponsored or endorsed by Mozilla**, and Mozilla may stop this working at any time. Firefox and the Firefox logo are trademarks of the Mozilla Foundation.

---

## All features

<details open>
<summary><b>Connecting</b></summary>

- **Protocols:** VLESS (Reality, XTLS Vision, xhttp, VLESS Encryption), VMess, Trojan, Shadowsocks, Hysteria2, TUIC.
- **Two cores:** [sing-box](https://github.com/SagerNet/sing-box) runs the VPN and everything it supports, and [Xray-core](https://github.com/XTLS/Xray-core) takes over the configs sing-box can't run (xhttp, VLESS Encryption, TCP with HTTP camouflage, mKCP, fragmenting).
- **Full VPN** for the whole phone, or **Per-App** for only the apps you choose.
- **Auto:** picks the fastest working server and keeps checking; if one fails, connections move on in a moment.
- **Switching servers without reconnecting:** Bridge checks the new one through the tunnel, and connects again from the start only if it doesn't answer.
- **Iranian sites go direct** (`.ir` and the Iran geoip/geosite lists). Iran's address for blocked sites (10.10.34.x) is refused at once.
- **Fast DNS (FakeIP):** new sites open without waiting for an address lookup. Off by default.

</details>

<details open>
<summary><b>Servers and subscriptions</b></summary>

- **Add them any way you like:** paste links, a subscription address or a whole JSON config from Xray, sing-box or Clash; scan a QR code; or open a link from another app. For a [BPB Panel](https://github.com/bia-pain-bache/BPB-Worker-Panel), the panel's own address is enough.
- **Subscriptions** each get a tab with the traffic left, days left, update and test. Configs are listed by ping, lowest first.
- **Share a config** as a link or a QR code.
- **Free public configs (off until you add them):** Bridge downloads its [daily list](https://github.com/m4hdisa/Bridge-configs), measures the configs on your network and keeps the fastest. **Nobody knows who runs these servers.** They can see your IP address and which sites you open, so use them to get online and for ordinary browsing, not for logins or anything sensitive.

</details>

<details>
<summary><b>Status and the rest</b></summary>

- **Live status:** a real request through the VPN, every second while Bridge is on screen, with the exit IP, country, city, ping, speed and traffic used.
- **The map** is drawn inside the app; no map service is asked.
- **Quick settings tile** to connect without opening the app.
- **Logs** of every core, with errors and warnings a tap away.
- **Updates:** Bridge finds new versions on GitHub, downloads one when you say so, checks its checksum and signature, and Android asks you before installing.
- **Privacy:** your servers and settings stay on the phone, and Bridge sends nothing about you anywhere. Its own requests stay outside the VPN; the local proxies it uses have a random password for each connection.

</details>

## Build from source

GitHub Actions builds everything; see [`build.yml`](.github/workflows/build.yml).

<details>
<summary><b>What it does, and building by hand</b></summary>

1. builds sing-box's Android library (`libbox.aar`) from source, without the parts Bridge doesn't use (Tailscale, NaiveProxy, OpenVPN...), so each APK is much smaller;
2. puts the official Xray build (`.github/get-xray.sh`), Aether's official Android build with its Psiphon client (`.github/get-aether.sh`) and Arman VPN's core (`.github/get-fox.sh`) for each processor type in the APK, checked against known hashes;
3. runs the unit tests and checks every generated config with `sing-box check` and `xray run -test`;
4. builds one APK per processor type: `arm64-v8a`, `armeabi-v7a` and `x86_64` (the emulator test);
5. starts a VLESS server and an Xray server (xhttp with REALITY) on the build machine, runs `ConnectTest` on an Android 14 emulator against them and through Free WARP, and keeps a screenshot of every page in English and Persian.

Release APKs come out unsigned and are signed with the release key, which is kept outside this repository.

To build by hand with JDK 17 or newer, put `libbox.aar` in `app/libs/` and `geoip-ir.srs` and `geosite-ir.srs` from [Iran-sing-box-rules](https://github.com/Chocolate4U/Iran-sing-box-rules) in `app/src/main/assets/rules/`, then:

```bash
bash .github/get-xray.sh
bash .github/get-aether.sh
bash .github/get-fox.sh
gradle :app:assembleDebug
```

`BRIDGE_SHOTS=<folder> gradle :app:testDebugUnitTest --tests '*PageShots'` draws every page on the build machine; the screenshots above come from it. The icons come from the Windows app's icon sets through `tools/gen-icons.mjs`; the map's land, borders and country points from Natural Earth through `tools/gen-map.mjs`.

</details>

## Third-party software

The APK includes these programs, all unmodified; their licenses are in it. Bridge is not associated with any of them, nor with Cloudflare, Psiphon Inc. or Mozilla.

- [sing-box](https://github.com/SagerNet/sing-box) (GPL-3.0-or-later) runs the VPN.
- [Xray-core](https://github.com/XTLS/Xray-core) (MPL-2.0) runs the servers only it can.
- [Aether](https://github.com/CluvexStudio/Aether) by CluvexStudio (AGPL-3.0), with [Psiphon](https://github.com/Psiphon-Labs/psiphon-tunnel-core) (GPL-3.0), runs Free WARP.
- [Arman VPN](https://github.com/armanlife/arman-vpn-client)'s core by armanlife (GPL-3.0) runs Firefox VPN.

Also used:

- [Iran-sing-box-rules](https://github.com/Chocolate4U/Iran-sing-box-rules) by Chocolate4U for the Iranian site and address lists.
- [Natural Earth](https://www.naturalearthdata.com) (public domain) for the map.
- [ZXing](https://github.com/zxing/zxing) and [zxing-android-embedded](https://github.com/journeyapps/zxing-android-embedded) (Apache-2.0) for QR codes.
- [Geist](https://github.com/vercel/geist-font) and [Vazirmatn](https://github.com/rastikerdar/vazirmatn) fonts (SIL Open Font License 1.1, see [`licenses/`](licenses)).
- [Lucide](https://lucide.dev) (ISC) and [Phosphor](https://phosphoricons.com) (MIT) icons; Cloudflare's logo from [Simple Icons](https://simpleicons.org) (CC0).
- How [ZedSecure](https://github.com/CluvexStudio/ZedSecure) runs several cores side by side was a reference for running Xray next to sing-box; no code is taken from it.

## License

Bridge is licensed under the [GNU General Public License v3.0 or later](LICENSE).
