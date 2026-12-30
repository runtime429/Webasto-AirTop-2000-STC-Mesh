# Webasto-AirTop-2000-STC-Mesh

## Android 0.28 und R17 · Diagnose mit Countdown

Über direktes Bluetooth kannst du die Diagnose schon während der ersten Temperaturmessung vormerken. **Beides lesen** fragt bei ruhender Heizung mit T114 R17 die Betriebsstunden und den Fehlerspeicher nach einem gemeinsamen Aufwecken ab. [Bedienung, Zeitablauf und Testplan](R17.md)

## Android 0.27 · T114-Bluetooth-Update

Unter **Firmware & Updates** zeigt die App die letzte Prüfung der Bluetooth-Dienste je Phase. Sie wartet auf die Ankündigung des gekoppelten Bootloaders und wiederholt bei frühem Fehler 4102 die Dienstsuche einmal. [Checkliste und Vorgehen nach einem Abbruch](Android/RELEASE.md#t114-und-dfu-fehler-4102)

## Android 0.26 · USB-Start

Android kann **W447 · Webasto** beim Anstecken des XIAO öffnen. Beim ersten Verbinden die App auswählen und, falls angeboten, die Auswahl speichern. Die App wiederholt den lokalen Verbindungsaufbau bei ausbleibenden Antworten. R16 bleibt unverändert. [Einrichtung und Fehlersuche](Android/RELEASE.md#usb-start-ab-android-026)

## Android 0.25 und R16 · Kontakt zum T114

Die Startseite zeigt das Alter der letzten bestätigten LoRa-Antwort. Die Verbindung des Handys zum XIAO steht separat darunter. R16 liefert Heizleistung für die dritte Kurve, erweitert die Diagnose nach einer kurzen Aufweckantwort und erfasst bei aktivem Mitschnitt auch Bluetooth-Ereignisse und direkte Befehle. [Anzeige, CSV, Messverfahren und Installation](R16.md)

## Android 0.24 · Bluetooth am T114 und Verbindung der App

**Aktivieren · 6 h** öffnet die Freigabe am T114. Die App bleibt dabei auf LoRa. Unter **Verbindung der App** kannst du anschließend zwischen **Bluetooth direkt** und **LoRa über XIAO** wechseln, ohne die Freigabe zu beenden. **T114 neu koppeln** hilft bei Problemen mit einer alten Smartphone-Kopplung. [Schritt für Schritt mit Android 0.24](Android/RELEASE.md#t114-mit-dem-smartphone-verbinden)

## Android 0.23 · APK herunterladen und später installieren

Die App lädt das Update auch während des Verbindungsaufbaus, einer Aufnahme oder des Heizbetriebs. Falls die Installation warten muss, zeigt sie den Grund an. Unter **Firmware & Updates → Geprüfte APK installieren** lässt sich die Installation nachholen. Wenn eine ältere App den Download bereits vor dem Start sperrt, die [APK direkt herunterladen](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/download/r17-android-v0.28/AirTop-Mesh-0.28.apk) und nach dem laufenden Vorgang über die bestehende App installieren.

## Kurze Aufweckantwort und Bluetooth-Update · R15 und Android 0.22

Bei einer bestimmten kurzen W-Bus-Antwort fragt der T114 einmal die Sensoren ab. Erst eine gültige Antwort mit ausgeschalteter Flamme erlaubt den nächsten Schritt eines bereits angeforderten Starts. Die App zeigt bei DFU-Fehlern die letzte Phase und den Fortschritt an. [Installation, Diagnose und Auswertung des Mitschnitts](R15.md)

## Heizstart nach einer Abfrage · T114 R14

Nach einer erfolgreichen W-Bus-Messung oder Einzeldiagnose kann der T114 für einen bestätigten Heizauftrag das erneute Aufwecken überspringen. Die Prüfung der 17 Sekunden Busruhe bleibt unverändert. Der T114 überwacht den Bus dafür bis zu 45 Sekunden. [Ablauf, Grenzen und Abgleich mit den Referenztelegrammen](R14.md)

## Mitschnitt über LoRa starten · ab Android 0.21 und T114 R13

Über den XIAO kann die App die Aufzeichnung ohne Zeitlimit starten und manuell beenden. Die Aufnahme bleibt auch nach Neustarts aktiviert. Am T114 bleibt Bluetooth dafür aus. Bei einer späteren direkten Bluetooth-Verbindung lädt die App fehlende Daten nach. [Anleitung für die Aufnahme ohne Bluetooth](R13.md)

Die Bluetooth-Freigabe endet nach sechs Stunden. Der Mitschnitt läuft weiter, bis er manuell beendet wird. Der LIN-Adapter bleibt dabei wach und benötigt mehr Strom. Der 128-KiB-Ringspeicher überschreibt bei Bedarf die ältesten Einträge. [CSV-Format und Speichergrenzen](R12.md)

**Praxistest steht aus.** Die echte Bluetooth-Verbindung, USB- und Bluetooth-Updates sowie der Mitschnitt am Fahrzeug sind noch zu prüfen.

[Android-App 0.28](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/download/r17-android-v0.28/AirTop-Mesh-0.28.apk) · [Signiertes Firmwarepaket R17](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/download/r17-android-v0.28/w447.ota) · [Updateablauf und Kompatibilität](Android/RELEASE.md)

Ab Version 0.17 prüft die App beim Start auf neuere stabile Releases und öffnet nach dem Download die Android-Installation. Die APK enthält keine Board-Firmware. Für die direkte T114-Verbindung und Diagnose ist mindestens R10 erforderlich. Der Ringspeicher ist ab T114 R12 verfügbar. Die dauerhafte Aufnahme erfordert App 0.21 und mindestens T114 R13.

Fernbedienung und Telemetrie für die **Webasto Air Top 2000 STC** über Meshtastic und W-Bus. Dieses unabhängige Projekt entstand an einem Mercedes Vito W447. Die Fahrzeugbezeichnung findet sich noch im Android-Design und im internen Protokoll.

```text
 Android  ── USB / Bluetooth ──┐
                              ▼
 Taster ──────────────── XIAO nRF52840
                              │
                         LoRa / Meshtastic
                              │
                        Heltec T114 V2
                              │ UART + Enable
                           NCV7329
                              │ W-Bus
                      Air Top 2000 STC
```

## Was funktioniert?

- Ein Tastendruck von zwei Sekunden fordert 40 Minuten bei 24 °C an. Ein erneuter langer Druck setzt die Restzeit auf 40 Minuten zurück. Die Empfangsbestätigung allein belegt keine Flamme.
- Die Android-App unterstützt Start mit Bestätigung, Stopp, Solltemperatur, 5 bis 120 Minuten Laufzeit und Live-Messwerte. Die verfügbaren Messwerte hängen vom Heizgerät und seinem Betriebszustand ab.
- Der T114 überwacht vor dem Fernstart den W-Bus. 17 Sekunden Ruhe sind die gewählte Reserve im Projekt. Sie schließen einen extern gestarteten Heizzyklus oder Nachlauf nicht sicher aus.
- Die App kann beide Boards einzeln per USB oder Bluetooth aktualisieren. [Anleitung für Firmwareupdates](R10.md) · Für R17 die Dateien aus dem aktuellen Release verwenden.

**[Offizielles Release R17 · Android 0.28](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/tag/r17-android-v0.28) · Praxistest steht aus**

Mit [T114-Bluetooth und Diagnose](R10.md) kann das Handy nach der Freigabe über den XIAO sechs Stunden direkt mit dem T114 kommunizieren. Die App bietet unter **Firmware & Updates** eine eigene Suche nach neueren stabilen APKs an. Die lokalen Builds und Emulatortests sind bestanden. Die Prüfung mit den echten Geräten und der Heizung steht aus.

## Von R8 auf R17

R8 enthält die Zuordnung im Programmcode. **Beide Boards benötigen einmal R17 per USB und die folgende Zuordnung.** Die vorhandenen Meshtastic-Identitäten erhalten und keinen Factory Reset durchführen. Bis zur Einrichtung der beiden Geräte bleibt die Heizungssteuerung gesperrt. Für die neuen Funktionen Android 0.28 und beide R17-Firmwares gemeinsam am Prüfstand einrichten.

## Einrichten über USB

Vorher die Heizung einschließlich Nachlauf beenden und die Boards von der Fahrzeuganlage trennen. Nur mit der jeweiligen USB-Stromversorgung arbeiten. Auf beiden Geräten Region, Funkprofil und Meshtastic-Erreichbarkeit vorab prüfen. Die USB-Konsole muss aktiv sein, das serielle Zusatzmodul aus und der GPS-Modus auf `NOT_PRESENT` stehen. Normales Bluetooth am XIAO aktivieren und am T114 deaktivieren.

In Android **Fahrzeug und Verbindung → Gerätepaar über USB einrichten** wählen. Nur ein Board gleichzeitig per USB-Datenkabel anschließen.

| Schritt | USB-Gerät | Vorgang |
|---|---|---|
| 1 | XIAO | Sender-ID und öffentlichen Schlüssel lesen |
| 2 | T114 | Empfänger-ID und öffentlichen Schlüssel lesen |
| 3 | T114 | Beide IDs prüfen, bestätigen und Sender im Empfänger speichern |
| 4 | XIAO | Denselben Sender wieder anschließen und Empfänger im Sender speichern |

Der Assistent überträgt ausschließlich öffentliche Identitäten. Bei Abbruch können dieselben Geräte erneut durch den Assistenten geführt werden. Eine fremde Zuordnung wird nicht überschrieben. Ein Gerätetausch erfordert eine gesonderte Wartung. Die Bluetooth-Kopplung von Telefon und XIAO erfolgt separat über das bisherige USB-Menü.

Die Zuordnung liegt in der internen Datei `/atpair9`. Beim Start prüft die Firmware beide Kopien und die eigene Identität. Reguläre Anwendungsupdates sollen die Datei erhalten. Ein Löschen des Dateisystems oder ein Wechsel der eigenen Identität erfordert eine erneute Einrichtung bzw. Wartung. Die App liest die Funkadresse und den Zielschlüssel pro Verbindung vom XIAO. Die Freigabe über Funk und die Anmeldung des Telefons bleiben getrennt.

## Firmware bauen

Eine separate Arbeitskopie von [Meshtastic 2.7.26](https://github.com/meshtastic/firmware/tree/54e0d8d0ab2ff56b3a9ce967e53f79e49af560fb) mit Submodulen anlegen. Aus `Firmware/` die Verzeichnisse `src` und `variants` mit der Arbeitskopie zusammenführen. Darin mit PlatformIO bauen.

```sh
pio run -e seeed_xiao_nrf52840_kit
pio run -e heltec-mesh-node-t114
```

Die T114-Variante ist für ein Board ohne Display und mit W-Bus-Transceiver ausgelegt. Vor dem Einsatz die lokale Abschaltung, Busbelegung und den Nachlauf prüfen. Die Fahrzeugfirmware kann echte Heizbefehle senden. Die [Herstellerhinweise](https://www.butlertechnik.com/downloads/cms/7339/webasto-air-top-2000-stc-heater-workshop-repair-manual.pdf#page=7) beachten. Nur im Freien testen.

## Android und Updates

Unter Windows mit JDK 21, Android SDK 35 und Build Tools 35.0.0 im Projektordner `./Android/build.ps1 -Sdk <SDK-Pfad> -Out ./build/android` aufrufen. Das Skript erzeugt eine Test-APK mit lokalem Debug-Zertifikat. Die App kann ohne eingebettetes Updatepaket gebaut werden. Fehlt `Android/assets/update.der`, übernimmt das Build-Skript den öffentlichen Prüfschlüssel aus `Android/project-update-key.b64`. Für eigene Releases vor dem Build einen eigenen öffentlichen Schlüssel hinterlegen. Ein geprüftes Offline-Paket kann mit `-IncludeFirmware` als `Android/assets/w447.ota` eingebettet werden.

### Aktualisierungen

Unter **Firmware & Updates** das signierte Paket `w447.ota` von GitHub abrufen oder eine lokale Datei importieren. Die App prüft die Signatur, beide Zielmodelle und die Paketrevision. Für die Installation auf jedem Board ist eine eigene Bestätigung erforderlich. Der Android-Download allein verändert die Boards nicht.

[Werkzeuge/paket.py](Werkzeuge/paket.py) prüft und signiert die beiden Nordic-Anwendungspakete. Es benötigt Python mit `cryptography`, ein eigenes P-256-Schlüsselpaar und den zugehörigen öffentlichen Schlüssel im DER-Format (SubjectPublicKeyInfo). Den privaten PEM-Schlüssel außerhalb des Repositorys verwahren. Die Signaturprüfung erfolgt in der App. Den USB-Wiederherstellungsweg vor jedem Bluetooth-Test prüfen.

## Tests und Simulator

- `./Tests/Pruefen.ps1 -Build ./build/test` prüft das Java-Protokoll. Mit `-Packages <Ordner>` werden zusätzlich lokale R17-Pakete und die Signatur geprüft.
- `python Tests/test_controller.py` prüft den Controller auf einem emulierten Cortex-M4. `python Tests/test_pair.py` prüft die Zuordnung für beide Boards mit einer simulierten Dateischnittstelle. `python Tests/test_direct.py` prüft die Bluetooth-Freigabe mit simulierter Uhr. Erfordert `arm-none-eabi-g++`, `pyelftools` und `unicorn`.
- [Simulator](Simulator/) enthält das ältere Windows-Heizungsmodell in C#. Der Modelltest läuft mit `--selftest`. Für serielle Simulation wäre die passende separate USB-Simulator-Firmware erforderlich. Die beiliegende T114-Firmware ist die Fahrzeugvariante.

## Herkunft

Die [Firmware](Firmware/) basiert auf Meshtastic und enthält dessen [GPL-Lizenz](Firmware/LICENSE). Für die eingebundenen Android-Komponenten gelten die [Hinweise zu Drittanbietern](Android/Lizenzen.txt). Dieses Projekt ist unabhängig von Webasto und den beteiligten Hardwareherstellern.
