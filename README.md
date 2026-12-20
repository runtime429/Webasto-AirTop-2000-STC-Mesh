# Webasto-AirTop-2000-STC-Mesh

**[Android-App 0.17 herunterladen](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/download/android-v0.17/AirTop-Mesh-0.17.apk)** · [Updateablauf und Kompatibilität](Android/RELEASE.md)

Ab Version 0.17 prüft die App beim Start auf neuere stabile Releases und öffnet nach dem Download die Android-Installation. Die APK enthält keine Board-Firmware. Für die direkte T114-Verbindung und Diagnose ist die separate R10-Firmware erforderlich.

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
- Die Updatefreigabe läuft über LoRa. Das Telefon überträgt die Firmware in Bluetooth-Reichweite direkt an das Zielgerät.

**Firmware R9 · experimenteller Quellstand**
Die Zuordnung der Geräte erfolgt jetzt über USB. Für alle Geräte desselben Boardtyps wird dieselbe Firmware gebaut. Die Tests im Emulator und der lokale Android-Build sind bestanden. Die neue USB-Einrichtung, die Speicherung auf den echten Boards und ein vollständiger Bluetooth-Updatevorgang mit Android stehen am Prüfstand noch aus. Es gibt noch keine freigegebenen R9-Binärdateien.

## Von R8 auf R9

R8 enthält die Zuordnung im Programmcode. **Beide Boards benötigen einmal R9 per USB und die folgende Zuordnung.** Die vorhandenen Meshtastic-Identitäten erhalten und keinen Factory Reset durchführen. Bis zur Einrichtung der beiden Geräte bleibt die Heizungssteuerung gesperrt. Für die normale Steuerung benötigt die App mindestens den R9-Sender. Erst umstellen, wenn beide Boards am Prüfstand verfügbar sind.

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

Im Menü **Firmware & Updates → Auf GitHub nach Updates suchen** ruft die App auf Wunsch [das Paket des letzten stabilen Releases](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/latest/download/w447.ota) per HTTPS ab. Ohne veröffentlichtes Paket ist eine Meldung zu fehlenden Updates zu erwarten. Die Anfrage enthält keine Gerätekennungen, Schlüssel oder Heizungswerte. Eine manuelle Dateiauswahl bleibt möglich. Die App prüft die Signatur, beide Zielmodelle und die Revision vor dem Import. Das Installieren erfordert eine eigene Bestätigung. Der Abruf aktualisiert die Firmwarepakete, die Android-App selbst wird separat installiert.

[Werkzeuge/paket.py](Werkzeuge/paket.py) prüft und signiert die beiden Nordic-Anwendungspakete. Es benötigt Python mit `cryptography`, ein eigenes P-256-Schlüsselpaar und den zugehörigen öffentlichen Schlüssel im DER-Format (SubjectPublicKeyInfo). Den privaten PEM-Schlüssel außerhalb des Repositorys verwahren. Die Signaturprüfung erfolgt in der App. Den USB-Wiederherstellungsweg vor jedem Bluetooth-Test prüfen.

## Tests und Simulator

- `./Tests/Pruefen.ps1 -Build ./build/test` prüft das Java-Protokoll. Mit `-Packages <Ordner>` werden zusätzlich lokale R10-Pakete und die Signatur geprüft.
- `python Tests/test_controller.py` prüft den Controller auf einem emulierten Cortex-M4. `python Tests/test_pair.py` prüft die Zuordnung für beide Boards mit einer simulierten Dateischnittstelle. Erfordert `arm-none-eabi-g++`, `pyelftools` und `unicorn`.
- [Simulator](Simulator/) enthält das ältere Windows-Heizungsmodell in C#. Der Modelltest läuft mit `--selftest`. Für serielle Simulation wäre die passende separate USB-Simulator-Firmware erforderlich. Die beiliegende T114-Firmware ist die Fahrzeugvariante.

## Herkunft

Die [Firmware](Firmware/) basiert auf Meshtastic und enthält dessen [GPL-Lizenz](Firmware/LICENSE). Für die eingebundenen Android-Komponenten gelten die [Hinweise zu Drittanbietern](Android/Lizenzen.txt). Dieses Projekt ist unabhängig von Webasto und den beteiligten Hardwareherstellern.
