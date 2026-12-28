# Android-App 0.21

Die [offizielle APK](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/download/r14-android-v0.21/AirTop-Mesh-0.21.apk) einmal über die bisherige, mit demselben Zertifikat signierte Version installieren. Ab Version 0.17 sucht die App beim Start nach Updates.

- Die App prüft die letzten 30 [GitHub-Releases](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases). Entwürfe und Vorabversionen werden übersprungen. Die Abfrage geht an GitHub und enthält keine Heizungsdaten oder Gerätekennungen.
- Wenn ein Update verfügbar ist, zeigt die App die neue Version an und lädt die APK direkt. Mit **Später** lässt sich die Installation zurückstellen. Bei erkanntem Heizbetrieb und laufenden Geräteupdates wird sie zurückgestellt.
- Die App prüft die von GitHub gemeldete SHA-256-Prüfsumme, Paketkennung, Versionsname, höheren Versionscode und die Übereinstimmung der Signatur. Android kann die Freigabe für diese Installationsquelle und eine Bestätigung verlangen. Nach der Installation die App neu öffnen.
- Unter **Firmware & Updates → Android-App → Update suchen** bleibt die manuelle Abfrage verfügbar. Offline funktioniert die Steuerung unabhängig von GitHub.

## Kompatibilität

Der [Heizstart nach einer Abfrage](../R14.md) ist eine Änderung der T114-Firmware in R14. Die im Release enthaltene APK 0.21 ist mit der APK aus dem vorherigen Release identisch. Nur das Firmwareupdate für den T114 ist für diese Änderung erforderlich.

[Dauerhafte Aufnahme über LoRa oder Bluetooth](../R13.md) erfordert App 0.21 und T114 R13. Bei R12 bleibt die Aufnahme an das Bluetooth-Fenster gebunden. Der Praxistest steht aus.

Der Download aktualisiert ausschließlich die App. Für den regulären Betrieb ist die USB-Zuordnung ab Firmware R9 erforderlich. Das sechs Stunden gültige Direktfenster und die lesende Diagnose setzen R10 auf beiden Boards voraus. Beim Wechsel von R8 zuerst beide Boards per USB aktualisieren und das Paar neu einrichten. [Anleitung zu USB und Bluetooth](../R10.md) Die APK enthält keine Board-Firmware. Der Funkbetrieb mit echten Geräten, die Diagnose am Fahrzeug und die Installation auf einem Android-Telefon stehen noch zur Prüfung aus.

## Künftige Veröffentlichungen

Neue fertige App- und Firmwareversionen werden nach den Softwaretests als offizielle, öffentliche GitHub-Releases veröffentlicht. Dazu gehören der zugehörige Quellstand und Tag, die APK bei App-Updates, das signierte Paket und beide UF2-Dateien bei Firmwareupdates sowie SHA256SUMS.txt. Noch ausstehende Praxistests im Release deutlich nennen. Vor dem Hochladen auf private Schlüssel und persönliche Gerätekennungen prüfen. Anschließend die öffentlichen Downloads, Prüfsummen und die Updateerkennung der App prüfen.

Eine stabile APK unter dem Namen `AirTop-Mesh-0.22.apk` oder beispielsweise `AirTop-Mesh-0.21.1.apk` als Release-Datei hochladen. Der numerische Versionsname muss zum Dateinamen passen. Versionscode erhöhen, die Paketkennung `de.vito.fernwaerme` beibehalten und mit demselben privaten App-Schlüssel signieren. Ein lokaler Neubau mit neu erzeugtem Testschlüssel ist eine andere Signatur. Private Schlüssel gehören weder ins Repository noch in Release-Dateien.

Der Standardschalter für ein zusätzliches lokales Firmwarepaket ist deaktiviert. Für einen privaten Prüfstandsbau kann `Android/build.ps1` mit `-IncludeFirmware` aufgerufen werden. Niemals eine APK mit ungetesteter Fahrzeugfirmware veröffentlichen.

Für ein gemeinsames Release den Tag beispielsweise `r14-android-v0.21` nennen und das mit Revision 14 signierte Paket als `w447.ota` anhängen. Die App prüft die größte Firmware-Revision der letzten 30 stabilen Einträge getrennt von der APK-Version. Tags für reine Firmwareupdates können beispielsweise `r13` heißen.
