# Wetter-Tablet für Home Assistant

Eine kleine native Android-App, die ein altes Tablet in eine Vollbild-Anzeige
für eine Wetterstation in [Home Assistant](https://www.home-assistant.io/) verwandelt.

Entstanden für ein **Odys Sense 7 Plus 3G** (Android 6.0.1, 1024×600). Der
System-WebView solcher Geräte ist so alt (hier Version 44 von 2015), dass das
HA-Frontend weder im Companion-App-WebView noch in Fully Kiosk läuft. Diese App
umgeht das: Sie rendert nichts Webbasiertes, sondern holt die Werte direkt über
die HA-REST-API und zeichnet sie mit nativen Android-Views.

## Funktionen

- Auf gute Lesbarkeit für ältere Menschen ausgelegt: wenige große Werte; Uhr, Datum und
  Sonnenzeiten nur klein in einer schmalen Seitenspalte
- Luftdruck als größte Kachel, darunter die Tendenz der letzten 3 Stunden in Klartext statt
  Zahlen: „stabil · ruhiges Wetter bleibt“, „steigt · Wetter wird freundlicher“,
  „fällt · Wetter wird schlechter“, „fällt stark · Regen und Wind möglich“ (ab −3 hPa),
  „fällt sehr stark · Sturm möglich“ (ab −6 hPa); Pfeil grün/rot. Im Hintergrund der Kachel
  blass die Verlaufskurve der letzten 24 Stunden (15-min-Mittel aus dem HA-Verlauf, rechts = jetzt)
- Temperatur mit gefühlter Temperatur (Windchill), Taupunkt und Tageshöchst-/-tiefstwert
  (aus dem HA-Verlauf seit Mitternacht, alle 10 min)
- Wind (Geschwindigkeit, Böen, stärkste Böe heute, Richtungspfeil, Beaufort), Regen (heute/Monat, Kachel
  färbt sich bei Nässe), Luftfeuchte (relativ und absolut)
- Unter dem Datum ein Gedenk- oder Aktionstag (z. B. „Siebenschläfertag“,
  „Welttag der Meteorologie“, „Martinstag“) an rund 150 Tagen im Jahr, fest in
  [`Gedenktage.java`](src/de/ha/wettertablet/Gedenktage.java) hinterlegt – ausgewählt aus
  Wikipedia ([Liste von Gedenk- und Aktionstagen](https://de.wikipedia.org/wiki/Liste_von_Gedenk-_und_Aktionstagen)
  und die Tagesartikel, CC BY-SA 4.0). Bewegliche Feste fehlen; an den übrigen Tagen bleibt die Zeile leer.
  Biertage haben Vorrang, auch die mit wechselndem Datum (IPA-Tag, Internationaler Tag des
  Bieres, Stout-Tag).
- Sonnenauf- und -untergang mit gezeichnetem Symbol und ausgeschriebenem Wort
- UV-Index ab Stufe 3 („UV-Index 6 · hoch“, farbig nach WHO-Skala), sonst ausgeblendet
- Mondphase als gezeichnete Scheibe mit Text („abnehmender Mond“, „Vollmond in 3 Tagen“,
  „Heute Vollmond“), offline berechnet nach Meeus – auf wenige Minuten genau
- Statuszeile (Verbindungsfehler, schwache Batterie der Station)
- Ausfallsicher: Fällt die Station oder Home Assistant aus, bleiben die letzten gültigen
  Werte stehen, werden aber **grau** dargestellt; die Statuszeile sagt, was fehlt und von
  wann die Werte sind („Wetterstation sendet nicht · Werte von 14:05“). Die Station gilt
  als stumm, wenn HA alle Rohwerte als `unavailable` meldet oder sich 60 min nichts
  geändert hat. Werte älter als 6 Stunden werden nicht mehr gezeigt. Die letzten Werte
  werden gespeichert und überstehen einen Neustart des Tablets.
- Aktualisierung alle 30 s, bei Fehlern schneller Neuversuch
- **Nachrichten aus Home Assistant:** Text in `input_text.wetter_tablet_nachricht` (z. B. per
  Skript „Nachricht an Wetter-Tablet“) erscheint als große Karte über der Anzeige und wird einmal
  vorgelesen (Android-Sprachausgabe, nicht von 1 bis 7 Uhr). Knöpfe „Nochmal vorlesen“ und
  „Gelesen“ – „Gelesen“ leert den Helfer in HA. Helfer anlegen: Einstellungen → Geräte & Dienste →
  Helfer → Text, max. 255 Zeichen
- Meldet das Tablet selbst an Home Assistant – über die `mobile_app`-Schnittstelle wie die
  offizielle Companion-App. In HA erscheint ein Gerät „Wetter-Tablet“ mit Akkustand,
  Ladezustand, Raumhelligkeit (Lichtsensor), WLAN-Signal, „Letzte Meldung“
  (einmal pro Minute; bleibt sie aus, ist das Tablet offline) und „Eingeschaltet“
  (geht bei Standby per Ein-Taste oder beim Ausschalten auf „aus“ – so lässt sich ein
  absichtliches Ausschalten in Warnungen ausnehmen; nicht während der Nachtabschaltung). Darüber lassen sich in HA
  Warnungen bauen, z. B. „Netzteil abgezogen“ oder „Tablet seit 10 min still“.
- **Bluetooth-Proxy** für Home Assistant (z. B. für
  [Bermuda](https://github.com/agittins/bermuda)): Die App gibt sich als ESPHome-Gerät mit
  passivem Bluetooth-Proxy aus (Native API, Port 6053, unverschlüsselt) und leitet alle
  empfangenen BLE-Werbepakete roh an HA weiter. Einbinden in HA: Integration „ESPHome“ →
  Host = IP des Tablets, Port 6053. Gescannt wird nur, solange HA verbunden ist.
  **Standardmäßig aus** – einschalten in den Einstellungen („Bluetooth-Proxy einschalten“,
  die App startet dabei neu; beim Ausschalten wird auch Bluetooth abgeschaltet).
  *Hinweis:* Beim Odys Sense 7 teilen sich WLAN (2,4 GHz) und Bluetooth einen Funkchip.
  Schon nach 10–40 s Scan verliert es die WLAN-Verbindung (`reason=4`, bei zwei
  Access Points oft nur als Wechsel für 0,3 s sichtbar). Der Proxy scannt deshalb in der
  sparsamsten Stufe, überwacht den WLAN-Treiber und pausiert beim ersten Abbruch sofort:
  10 min, bei weiteren Abbrüchen jeweils doppelt so lange (bis 4 h); nach 30 min stabilem
  Scan wieder ab 10 min. Ohne WLAN wird nie gescannt. Auf diesem Gerät trägt der Proxy
  daher kaum etwas bei – auf Tablets mit getrennten Funkchips sollte er gut laufen.
- Sensor- und Bluetooth-Test in den Einstellungen: zeigen, welche der vom Tablet
  gemeldeten Sensoren wirklich Werte liefern bzw. wie gut Bluetooth empfängt
- Drei Design-Einstellungen: dunkel, hell in Creme (kein Weiß, dunkelbraune Schrift) oder
  automatisch – tags hell, nachts dunkel (nach `sun.sun`). Umschalten in den Einstellungen
- Barrierearm: Alle Texte erreichen in beiden Designs mindestens 4,5:1 Kontrast, große Werte und
  Symbole mindestens 3:1 (WCAG 2.1 AA) – prüfbar mit `python tools/kontrast.py`. Informationen
  hängen nie nur an der Farbe (Pfeil + Text beim Luftdruck, „nass“ beim Regen, Stufe beim UV-Index);
  kleinste Schrift 16 sp; Symbole haben Beschreibungen für Vorlese-Software
- Schutz vor Nachbildern: Die ganze Anzeige wandert alle 3 Minuten unmerklich um bis zu
  3 Pixel (Pixel-Shift), damit nichts wochenlang auf denselben Pixeln steht
- Fest im Querformat, Vollbild ohne System-Leisten
- Läuft als **Startbildschirm** (HOME) und startet nach dem Booten automatisch
- Nachts (`sun.sun` = `below_horizon`) wird das Display stark gedimmt
- Von 1 bis 7 Uhr ist das Display ganz aus (Hintergrundbeleuchtung aus); um 7 Uhr weckt die
  App es selbst wieder. Nachts zeigt die Ein-Taste die Anzeige kurz an
- Keine Wettervorhersage – nur die Messwerte der eigenen Station

## Voraussetzungen

- Android 5.0 oder neuer (getestet mit Android 6.0.1)
- Home Assistant im lokalen Netz, erreichbar per HTTP
- Ein langlebiges Zugangstoken (HA → Profil → Sicherheit → „Langlebige Zugangstoken“).
  Am besten für einen eigenen Nicht-Admin-Benutzer.

## An die eigene Station anpassen

Die Entitäts-IDs stehen fest in
[`src/de/ha/wettertablet/MainActivity.java`](src/de/ha/wettertablet/MainActivity.java)
(Konstanten am Anfang der Klasse). Die meisten kommen direkt von einer Ecowitt-WS90
(hier als `sensor.garagendach_sbws_90cm_6e88_*` eingebunden); dafür reicht es,
das Präfix `P` anzupassen.

Einige Werte sind in HA selbst abgeleitete Template-Sensoren und müssen bei dir
entweder ebenfalls existieren oder angepasst werden:

| Konstante | Entität | Bedeutung |
|---|---|---|
| `CHILL` | `sensor.draussen_wind_chill` | Windchill |
| `DIR_TXT` | `sensor.windrichtung_garagendach` | Windrichtung als Text (N, NO, …) |
| `BFT` | `sensor.windstarke_garagendach` | Windstärke in Beaufort |
| `ABS_HUM` | `sensor.draussen_absolute_luftfeuchtigkeit` | Absolute Feuchte (z. B. per [Thermal Comfort](https://github.com/dolezsa/thermal_comfort)) |
| `PRESS` | `sensor.luftdruck_meereshohe_garagendach` | Luftdruck auf Meereshöhe |
| `PRESS_TREND` | `sensor.luftdruck_tendenz_3h_garagendach` | Druckänderung der letzten 3 h |

Die voreingestellte HA-Adresse (`DEFAULT_URL` in
[`Config.java`](src/de/ha/wettertablet/Config.java)) lässt sich auch später in der
App ändern.

## Bauen

Ohne Gradle, nur mit den Android-Build-Tools:

```bash
bash build.sh
```

Benötigt werden ein JDK (17) im `PATH`, das Android SDK mit `build-tools` und einer
`platforms`-Version (Standard: `%LOCALAPPDATA%\Android\Sdk`, sonst `ANDROID_HOME`
setzen) sowie Python. Das Skript nimmt die jeweils neuesten Build-Tools und
Plattform, signiert mit dem Debug-Keystore (wird bei Bedarf angelegt, alternativ
`KEYSTORE` setzen) und erzeugt `wetter-tablet.apk`.

Unter Windows läuft es in Git Bash.

## Installieren und einrichten

```bash
adb install -r wetter-tablet.apk
```

Das Token kommt auf eine von zwei Arten in die App:

1. **In der App:** lange auf die Uhr drücken → Einstellungen → HA-Adresse und Token eintragen.
2. **Per Datei:** Token in eine Textdatei schreiben und aufs Tablet kopieren. Die App
   liest sie beim Start ein und **löscht sie danach**:

   ```bash
   adb push token.txt /sdcard/Download/ha_token.txt
   ```
   In Git Bash ggf. `MSYS_NO_PATHCONV=1` voranstellen, damit der Pfad nicht umgeschrieben wird.

Danach die Home-Taste drücken und „Wetter“ als Standard-Startbildschirm wählen.
Die App hält das Display selbst wach (außer nachts von 1 bis 7 Uhr). Damit es nachts
ausgehen kann, darf das System es nicht dauerhaft anlassen:

```bash
adb shell settings put global stay_on_while_plugged_in 0
adb shell settings put system screen_off_timeout 60000
```

## Sicherheit

Das Token liegt in den privaten App-Einstellungen. Die App spricht HA per
unverschlüsseltem HTTP im lokalen Netz an (`usesCleartextTraffic`); für den
Einsatz außerhalb des Heimnetzes ist sie nicht gedacht. Auch der Bluetooth-Proxy auf Port 6053
ist unverschlüsselt und ohne Passwort – jedes Gerät im Heimnetz kann sich damit verbinden.
