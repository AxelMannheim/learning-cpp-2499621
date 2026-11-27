# Lokal Player – Android-App für Musik & Podcasts

Spielt Musik und Podcasts ab, die lokal auf dem Handy gespeichert sind.

## Funktionen
- **Aufklappbare Gruppen** zum schnellen Durchscrollen: Musik nach Album, Künstler, Ordner, Titel (A–Z) oder
  Dateiname (A–Z); Podcasts nach Sendung, Ordner, Titel oder Dateiname. Aufgeklappte Gruppen haben eine eigene Suche.
- Sortierung innerhalb der Gruppen nach Titel, Dateiname, Track-Nummer oder Neueste zuerst
- Bei jedem Titel und jeder Folge wird der Dateiname angezeigt
- **Musik**: alle Titel, Suche, Sortieren nach Titel/Künstler/Album/Neueste, „Alle abspielen“, Zufallswiedergabe, Wiederholen
- **Podcasts**: nach Sendung gruppiert, **merkt sich die Hörposition** jeder Folge, „gehört“-Markierung, Gehörte ausblenden,
  10 s zurück / 30 s vor, Geschwindigkeit 0,8×–2×
- Wiedergabe im Hintergrund, Steuerung über Benachrichtigung, Sperrbildschirm und Bluetooth-/Kopfhörertasten
- Pausiert automatisch, wenn Kopfhörer abgezogen werden

## Welche Dateien sind Podcasts?
Dateien im Ordner `Podcasts` (oder in einem Ordner mit „Podcast“ im Namen) sowie Hörbücher (`Audiobooks`).
Alles andere erscheint unter „Musik“. Sprachnachrichten von WhatsApp/Telegram/Signal werden ausgeblendet.

## APK bekommen
GitHub → Tab **Actions** → Workflow „Android Musik-Player bauen“ → neuester Lauf → unten bei *Artifacts*
`LokalPlayer-apk` herunterladen, entpacken und `app-debug.apk` auf dem Handy öffnen
(einmalig „Installation aus unbekannten Quellen“ erlauben).

Selbst bauen: `./gradlew assembleDebug` (benötigt JDK 17 und Android SDK, z. B. über Android Studio).
