# Carbon Telefon

Die Telefon-App von **Carbon OS**: Anrufe als Pop-up von oben oder im Vollbild, Kontakte, Anrufliste und Ziffern. Für GrapheneOS und jedes Android ab Version 12. Ohne Google-Dienste. Ins Internet geht die App nur, wenn man in den Einstellungen nach Updates sucht.

## APK bekommen

Unter **Releases** liegt immer die neueste `Carbon-Telefon.apk`. Nach jeder Änderung baut GitHub unter **Actions** von selbst eine neue.

Der frühere Carbon Launcher liegt vollständig im Zweig `launcher-sicherung`.

## Erster Start

Die App zeigt „Einrichtung“. Dort der Reihe nach auf **Erlauben** tippen:

- Standard-Telefon-App
- Telefon, Kontakte, Anrufliste
- Pop-up über anderen Apps
- Mitteilungen
- Geräte in der Nähe (freiwillig: Namen von Kopfhörer und Auto)
- Mini-Leiste in der Notch (freiwillig: Bedienungshilfe, liest nichts mit)

Blockiert Android einen Punkt mit „Eingeschränkte Einstellung“ oder „Zugriff verweigert“:
**Einstellungen → Apps → Telefon → drei Punkte oben rechts → Eingeschränkte Einstellungen zulassen**, dann noch einmal versuchen.

Zurück zur alten Telefon-App geht es jederzeit unter **Einstellungen → Apps → Standard-Apps → Telefon-App**.

## Updates: Signierschlüssel

Die App wird mit dem Schlüssel aus den Secrets `SIGNING_KEYSTORE` und `SIGNING_PASSWORD` signiert. So lassen sich Updates einfach über die alte Version installieren: in der App unter Einstellungen → Nach Updates suchen.

## Gespräche aufnehmen

Android gibt den Ton eines Telefonats nur vorinstallierten System-Apps. Deshalb gibt es hier keine Aufnahme. Als System-App in einem eigenen Carbon-OS-Build wäre sie möglich.

## Aufbau

| Datei | Inhalt |
|---|---|
| `CallService.kt` | Verbindung zum System, Pop-up-Fenster, Mitteilung, Ton-Ausgabe |
| `Hub.kt` | Zustand aller Anrufe, alle Knöpfe |
| `CallUi.kt` | Pop-up, Mini-Leiste, Vollbild |
| `AppUi.kt` | Anrufe, Kontakte, Ziffern, Einstellungen |
| `Kit.kt` | Farben, Symbole, Flächen, Knöpfe |
| `Repo.kt` | Kontakte, Anrufliste, gesperrte Nummern |

Schrift: Google Sans Flex, SIL Open Font License 1.1 (siehe `FONT-LIZENZ.txt`).
