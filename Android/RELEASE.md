# Android-App 0.20

Die [offizielle APK](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/download/r12-android-v0.20/AirTop-Mesh-0.20.apk) einmal über die bisherige, mit demselben Zertifikat signierte Version installieren. Ab Version 0.17 sucht die App beim Start nach Updates.

- Die App prüft die letzten 30 [GitHub-Releases](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases). Entwürfe und Vorabversionen werden übersprungen. Die Abfrage geht an GitHub und enthält keine Heizungsdaten oder Gerätekennungen.
- Wenn ein Update verfügbar ist, zeigt die App die neue Version an und lädt die APK direkt. Mit **Später** lässt sich die Installation zurückstellen. Bei erkanntem Heizbetrieb und laufenden Geräteupdates wird sie zurückgestellt.
- Die App prüft die von GitHub gemeldete SHA-256-Prüfsumme, Paketkennung, Versionsname, höheren Versionscode und die Übereinstimmung der Signatur. Android kann die Freigabe für diese Installationsquelle und eine Bestätigung verlangen. Nach der Installation die App neu öffnen.
- Unter **Firmware & Updates → Android-App → Update suchen** bleibt die manuelle Abfrage verfügbar. Offline funktioniert die Steuerung unabhängig von GitHub.

## Kompatibilität

[Ringspeicher für W-Bus und LoRa](../R12.md) erfordert Android 0.20 und einen direkt verbundenen T114 mit R12. Der Praxistest steht aus.

Der Download aktualisiert ausschließlich die App. Für den regulären Betrieb ist die USB-Zuordnung ab Firmware R9 erforderlich. Das sechs Stunden gültige Direktfenster und die lesende Diagnose setzen R10 auf beiden Boards voraus. Beim Wechsel von R8 zuerst beide Boards per USB aktualisieren und das Paar neu einrichten. [Anleitung zu USB und Bluetooth](../R10.md) Die APK enthält keine Board-Firmware. Der Funkbetrieb mit echten Geräten, die Diagnose am Fahrzeug und die Installation auf einem Android-Telefon stehen noch zur Prüfung aus.

## Künftige Veröffentlichungen

Eine stabile APK unter dem Namen `AirTop-Mesh-0.21.apk` oder beispielsweise `AirTop-Mesh-0.20.1.apk` als Release-Datei hochladen. Der numerische Versionsname muss zum Dateinamen passen. Versionscode erhöhen, die Paketkennung `de.vito.fernwaerme` beibehalten und mit demselben privaten App-Schlüssel signieren. Ein lokaler Neubau mit neu erzeugtem Testschlüssel ist eine andere Signatur. Private Schlüssel gehören weder ins Repository noch in Release-Dateien.

Der Standardschalter für ein zusätzliches lokales Firmwarepaket ist deaktiviert. Für einen privaten Prüfstandsbau kann `Android/build.ps1` mit `-IncludeFirmware` aufgerufen werden. Niemals eine APK mit ungetesteter Fahrzeugfirmware veröffentlichen.

Für ein gemeinsames Release den Tag beispielsweise `r12-android-v0.20` nennen und das mit Revision 12 signierte Paket als `w447.ota` anhängen. Die App prüft die größte Firmware-Revision der letzten 30 stabilen Einträge getrennt von der APK-Version. Tags für reine Firmwareupdates können beispielsweise `r12` heißen.
