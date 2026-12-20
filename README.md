# Webasto-AirTop-2000-STC-Mesh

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

**Entwicklungsstand R8 · Android 0.14** — Experimenteller Quellstand. USB-Installation und Funkkommunikation wurden mit einem individuellen Gerätepaar geprüft. Die Bluetooth-Freigabe erreichte den Bootloader. In der Windows-VM scheiterte die Dienstabfrage vor dem Schreiben. Die letzte Korrektur und das vollständige Android-Update sind noch am Gerät zu prüfen.

## Eigene Geräte konfigurieren

Das Repository enthält keine persönliche Firmware oder APK. Beide Geräte benötigen ihre eigenen Meshtastic-Identitäten. Eine Änderung der Identitäten erfordert eine neue Zuordnung in beiden Firmware-Builds und der App.

1. Zunächst auf dem Prüfstand ohne angeschlossene Heizung arbeiten. Beide Meshtastic-Geräte einrichten und die gegenseitige Erreichbarkeit prüfen. Die Node-IDs und **öffentlichen** Schlüssel der beiden Geräte auslesen.
2. [pair.example.json](pair.example.json) als `pair.local.json` kopieren. Pro Gerät die achtstellige Hex-ID und den öffentlichen Schlüssel in Base64 oder Hex eintragen. Private Schlüssel gehören niemals in diese Datei.
3. Im Projektverzeichnis `python configure.py` ausführen. Das erzeugt die Zuordnung für beide Boards, die XIAO-Buildkonfiguration und die Android-Datei `Wire.java`. Die erzeugten Dateien bleiben lokal.
4. Eine separate Arbeitskopie von [Meshtastic 2.7.26](https://github.com/meshtastic/firmware/tree/54e0d8d0ab2ff56b3a9ce967e53f79e49af560fb) mit Submodulen anlegen. Aus `Firmware/` die Verzeichnisse `src` und `variants` mit der Arbeitskopie zusammenführen. Darin mit PlatformIO bauen.

```sh
pio run -e seeed_xiao_nrf52840_kit
pio run -e heltec-mesh-node-t114
```

Die T114-Variante ist für ein Board ohne Display und mit W-Bus-Transceiver ausgelegt. Vor dem Einsatz die lokale Abschaltung, Busbelegung und den Nachlauf prüfen. Die Fahrzeugfirmware kann echte Heizbefehle senden. Die [Herstellerhinweise](https://www.butlertechnik.com/downloads/cms/7339/webasto-air-top-2000-stc-heater-workshop-repair-manual.pdf#page=7) beachten. Nur im Freien testen.

## Android und Updates

Unter Windows mit JDK 21, Android SDK 35 und Build Tools 35.0.0 im Projektordner `./Android/build.ps1 -Sdk <SDK-Pfad> -Out ./build/android` aufrufen. Das Skript erzeugt eine Test-APK mit lokalem Debug-Zertifikat. Die App kann ohne eingebettetes Updatepaket gebaut werden. Für die Firmware-Updatefunktion müssen vor dem APK-Build die eigenen Dateien `Android/assets/update.der` und `Android/assets/w447.ota` bereitliegen.

[Werkzeuge/paket.py](Werkzeuge/paket.py) prüft und signiert die beiden Nordic-Anwendungspakete. Es benötigt Python mit `cryptography`, ein eigenes P-256-Schlüsselpaar und den zugehörigen öffentlichen Schlüssel im DER-Format (SubjectPublicKeyInfo). Den privaten PEM-Schlüssel außerhalb des Repositorys verwahren. Die Signaturprüfung erfolgt in der App. Den USB-Wiederherstellungsweg vor jedem Bluetooth-Test prüfen.

## Tests und Simulator

- Für reine Softwaretests in einer separaten Kopie `python configure.py --test` ausführen. Dies überschreibt die generierten Dateien mit Testwerten. Keine daraus entstandenen Programme aufspielen.
- `./Tests/Pruefen.ps1 -Build ./build/test` prüft das Java-Protokoll. Die zusätzlichen Signaturtests benötigen lokale R8-Pakete.
- `python Tests/test_controller.py` prüft den Controller auf einem emulierten Cortex-M4. Erfordert `arm-none-eabi-g++`, `pyelftools` und `unicorn`.
- [Simulator](Simulator/) enthält das ältere Windows-Heizungsmodell in C#. Der Modelltest läuft mit `--selftest`. Für serielle Simulation wäre die passende separate USB-Simulator-Firmware erforderlich. Die beiliegende T114-Firmware ist die Fahrzeugvariante.

## Herkunft

Die [Firmware](Firmware/) basiert auf Meshtastic und enthält dessen [GPL-Lizenz](Firmware/LICENSE). Für die eingebundenen Android-Komponenten gelten die [Hinweise zu Drittanbietern](Android/Lizenzen.txt). Dieses Projekt ist unabhängig von Webasto und den beteiligten Hardwareherstellern.
