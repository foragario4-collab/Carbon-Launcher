# Carbon Launcher

Der Startbildschirm von **Carbon OS** – ruhig, weich, im Apple-Look. Läuft auf GrapheneOS (ohne Google-Dienste) und jedem Android ab Version 10.

Carbon OS · basiert auf GrapheneOS.

## Was Version 0.1 kann

- Startbildschirm mit Uhr-Widget, mehreren Seiten, Seiten-Punkten und Dock (4 Apps)
- Alle Apps: Nach oben wischen, Suche, A–Z-Leiste
- Echte App-Icons werden automatisch in den Carbon-Stil umgewandelt (oder Original, einstellbar)
- Hell/Dunkel (oder wie das System), Akzentfarbe, 4 oder 5 Spalten, Dock mit/ohne Namen
- Lange drücken auf eine App: zum Startbildschirm, ins Dock, App-Info, Deinstallieren
- Lange drücken auf eine freie Stelle: Einstellungen
- Nach unten wischen: Benachrichtigungen

## Einmalig einrichten: Signierschlüssel

Die App wird immer mit demselben geheimen Schlüssel signiert. Er liegt nicht im Repo, sondern in GitHub:
**Settings → Secrets and variables → Actions → New repository secret**

- `SIGNING_KEYSTORE` – Inhalt der Datei `SIGNING_KEYSTORE.txt`
- `SIGNING_PASSWORD` – Inhalt der Datei `SIGNING_PASSWORD.txt`

Die beiden Dateien gut aufheben (nicht ins Repo hochladen). Ohne denselben Schlüssel lassen sich später keine Updates über die alte Version installieren.

## Updates

In den Einstellungen (lange auf eine freie Stelle drücken) gibt es **Nach Updates suchen**.
Ein Tipp prüft, lädt und installiert die neueste Version von GitHub.
Beim ersten Mal fragt Android einmalig, ob Carbon Apps installieren darf – danach laufen Updates ohne Nachfrage (ab Android 12).

## APK bekommen

1. Den Ordner in ein neues GitHub-Repository hochladen (z. B. `Carbon-Launcher`).
2. Unter **Actions** baut GitHub die App automatisch („APK bauen“).
3. Wenn der Lauf grün ist: unter **Releases** die neueste `Carbon-Launcher.apk` herunterladen und installieren.
4. In der App unten „Als Standard-Startbildschirm festlegen“ tippen und **Carbon** wählen.

Updates lassen sich einfach über die alte Version installieren (immer derselbe Signierschlüssel aus den Secrets).
