# Android-App 0.28

Die [offizielle APK](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/download/r17-android-v0.28/AirTop-Mesh-0.28.apk) einmal über die bisherige, mit demselben Zertifikat signierte Version installieren. Ab Version 0.17 sucht die App beim Start nach Updates.

- Die App prüft die letzten 30 [GitHub-Releases](https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases). Entwürfe und Vorabversionen werden übersprungen. Die Abfrage geht an GitHub und enthält keine Heizungsdaten oder Gerätekennungen.
- Ab 0.23 lädt die App neuere APKs unabhängig vom Verbindungsaufbau und Heizbetrieb herunter. Die Installation trennt die Verbindung. Bei laufendem Geräteupdate, USB-Einrichtung, Heizbetrieb, direkter Aufnahme, ausstehendem Befehl oder Verbindungsaufbau zeigt die App an, worauf sie wartet. Nach dem Ende des Vorgangs unter **Firmware & Updates → Geprüfte APK installieren** fortfahren.
- **Später** lässt den Download im Hintergrund des Dialogs abschließen, solange die App läuft. Die geprüfte APK bleibt im privaten App-Cache. Beim erneuten Versuch prüft die App die Datei erneut und lädt sie nur bei Bedarf neu. Nach einem Neustart benötigt die App für den Abgleich mit GitHub Internetzugang.
- Falls eine alte Version nur „Neue App verfügbar“ anzeigt, die oben verlinkte APK einmal direkt öffnen und über die vorhandene App installieren, sobald die Heizung und laufende Vorgänge beendet sind. Eine Deinstallation ist nicht erforderlich.
- Die App prüft die von GitHub gemeldete SHA-256-Prüfsumme, Paketkennung, Versionsname, höheren Versionscode und die Übereinstimmung der Signatur. Android kann die Freigabe für diese Installationsquelle und eine Bestätigung verlangen. Nach der Installation die App neu öffnen.
- Unter **Firmware & Updates → Android-App → Update suchen** bleibt die manuelle Abfrage verfügbar. Offline funktioniert die Steuerung unabhängig von GitHub.

## Diagnose ab Android 0.28

Bei direkter Bluetooth-Verbindung die Betriebsstunden, den Fehlerspeicher oder **Beides lesen** auswählen. Die App wartet auf eine laufende Messung und zeigt die jeweilige Wartezeit an. Mit T114 R17 genügt bei ruhender Heizung ein gemeinsames Aufwecken. [Ablauf, Wartezeiten und Kompatibilität](../R17.md)

## T114 und DFU-Fehler 4102

Unter **Firmware & Updates** steht die Bluetooth-Checkliste auch ohne Verbindung zur Verfügung. Sie zeigt die letzte Beobachtung je Phase im aktuellen App-Prozess. **Offen** bedeutet, dass die App diesen Schritt noch nicht geprüft hat. Die Anzeige selbst startet weder Bluetooth noch ein Update. Die App speichert diese Liste nicht dauerhaft.

| Prüfschritt | Bedeutung |
| --- | --- |
| Webasto und Freigabe | Dienst der normalen Firmware und Steuermerkmal für den Bootloaderwechsel |
| T114_DFU | Aktuelle Ankündigung des gekoppelten T114 mit passender Adresse, Name und DFU-Dienst |
| DFU-Dienst 1530 | Android sieht den Nordic-Legacy-DFU-Dienst nach dem Verbinden |
| Steuerung 1531 und Benachrichtigungen 2902 | Steuermerkmal und Deskriptor für die Rückmeldungen des Bootloaders |
| Daten 1532 | Merkmal für die Übertragung des Firmwarepakets |

Die [Meshtastic-Bootloader-Dokumentation](https://github.com/meshtastic/nRF52_Bootloader/tree/2.6.3) beschreibt die Übergabe der Kopplung. Der gekoppelte T114 behält seine Adresse. Wird der Bootloader angekündigt, Android meldet aber weiter den normalen Webasto-Dienst, ist eine veraltete Diensteliste möglich. Fehler 4102 allein beweist die Ursache nicht. Der [Nordic-Protokolltreiber](src/no/nordicsemi/android/dfu/LegacyDfuImpl.java) benötigt alle oben genannten DFU-Merkmale.

Bei 4102 Typ 0 vor der ersten Fortschrittsmeldung versucht die App, die Diensteliste zu erneuern und den Bootloader einmal neu zu suchen. Android kann die Aktualisierung ablehnen. Schon bei gemeldeten 0 % gibt es diesen automatischen Neuversuch nicht mehr. Die Suche ist auf den gekoppelten T114 mit dem Ankündigungsformat von Bootloader 2.6.3 ausgelegt. Bei abweichendem Namen, anderer Adresse oder fehlender Dienstkennung stoppt die App vor der Übertragung.

### Nach einem abgebrochenen Versuch

1. Antwortet der T114 wieder über LoRa, **Bluetooth · T114 aktualisieren** über den XIAO verwenden. **Abgebrochenes Update wiederholen** ist nur für einen noch laufenden Bootloader mit demselben Paket gedacht. Eine neue bestätigte LoRa-Antwort außerhalb des Updates entfernt die alte Wiederholungsoption für den T114.
2. Vor dem Update Heizung und Nachlauf vollständig beenden. Aufnahme beenden und T114-Bluetooth deaktivieren. Bei stabiler Versorgung mit dem XIAO verbinden, in der Nähe bleiben und den regulären Updatevorgang bestätigen.
3. Bei erneuter Störung die Checkliste und den Fehlertext vor dem Schließen sichern. Bei unklarem Zustand das [USB-Verfahren am Prüfstand](../R10.md) verwenden. Während der Übertragung weder zurücksetzen noch die Stromversorgung trennen.

## USB-Start ab Android 0.26

1. App installieren und den XIAO im normalen Betrieb mit einem USB-Datenkabel an das entsperrte Smartphone anschließen.
2. Im Android-Dialog **W447 · Webasto** auswählen. Falls angeboten, **Immer öffnen** bestätigen. Android verwaltet diese Zuordnung. Öffnet sich eine andere App, deren USB-Standardzuordnung in den Android-App-Einstellungen aufheben und den XIAO erneut anstecken.
3. Die App prüft den XIAO und lädt danach wie gewohnt die ersten Messwerte. Die Freigabe und das Anstecken starten keine Heizung. Für diese App-Änderung ist kein Flashen notwendig.

Der Android-Gerätefilter erfasst die beiden unterstützten USB-Kennungen des XIAO im normalen Betrieb. Geräte mit derselben Kennung können ebenfalls den Auswahldialog auslösen. Die App prüft zusätzlich die serielle Schnittstelle und das Geräteprofil. Eine laufende direkte Bluetooth-Sitzung zum T114 bleibt bestehen. [Android USB-Host-Dokumentation](https://developer.android.com/develop/connectivity/usb/host)

### Fehlersuche

Bislang wurden die ersten Anfragen direkt nacheinander gesendet. Jetzt wartet die App auf die lokale XIAO-Antwort und fordert danach die Meshtastic-Konfiguration an. Sie wiederholt nur die fehlende Initialisierung. Nach acht Sekunden ohne Fortschritt kann sie den Port neu öffnen. Der erste Aufbau hat insgesamt drei Öffnungsversuche und ein Zeitbudget von 30 Sekunden. Bei einer späteren Unterbrechung gilt weiterhin die Wiederverbindungsfrist von 60 Sekunden.

| Meldung | Wo der Aufbau stockt |
| --- | --- |
| USB-Port nicht verfügbar | Gerät, Freigabe oder serieller Port |
| XIAO antwortet nicht | Erste Antwort des Senders über USB |
| Meshtastic-Konfiguration fehlt | Absenderkennung oder Abschluss der Konfiguration |
| XIAO-Profil fehlt | Geräteprofil nach Abschluss der Konfiguration |
| LoRa · warte auf T114 | USB ist bereit. Die Antwort des Empfängers steht noch aus. |

## Neu in Android 0.25

[Letzte LoRa-Antwort, Heizleistung in Watt, Bluetooth-Mitschnitt und Diagnose](../R16.md). Zuerst die App installieren. Die Anzeige des Funkkontakts funktioniert auch mit R15. Für Leistung, neue Debug-Einträge und Diagnose nach Kurzantwort ist R16 auf dem T114 erforderlich.

## T114 mit dem Smartphone verbinden

Im Menü **Fahrzeug und Verbindung** gibt es zwei getrennte Bereiche. Android 0.28 funktioniert auch mit der bisherigen Firmware R15.

| Bereich | Auswahl | Wirkung |
| --- | --- | --- |
| Bluetooth am T114 | Aktivieren · 6 h | Der XIAO fordert die Freigabe per LoRa an. Die App bleibt auf LoRa. |
| Verbindung der App | Bluetooth direkt | Das Handy verbindet sich mit W447-T114. Erst nach der Bestätigung kann der XIAO ausgeschaltet werden. |
| Verbindung der App | LoRa über XIAO | Die App wechselt zum Sender. Dafür den XIAO einschalten. Das Bluetooth-Fenster am T114 läuft weiter. |
| Bluetooth am T114 | Deaktivieren | Schließt die Freigabe für alle Handys. Aus der Direktverbindung versucht die App zum XIAO zurückzukehren. |

Die Restzeit basiert auf der letzten Bestätigung für dieses Handy. Nach einem Neustart des T114 oder dem Schließen über ein anderes Handy kann der angezeigte Stand veraltet sein. Dann über den XIAO deaktivieren und erneut aktivieren. Eine fehlende Bestätigung lässt den Zustand offen. Der zuletzt gewählte Direktweg wird nur bei gültiger Freigabe wieder aufgenommen. Läuft das Fenster ab, versucht die App zum XIAO zurückzukehren. Ein Wechsel des Verbindungswegs beendet keinen Heizzyklus. Die dauerhafte Aufnahme ab R15 bleibt aktiv, bis du sie ausdrücklich ausschaltest.

### T114 neu koppeln

1. **LoRa über XIAO** wählen und die T114-Antwort abwarten. Wenn eine Messung läuft, deren Ende abwarten.
2. **T114 neu koppeln → Android öffnen** wählen. Nur **W447-T114** in Android entkoppeln, falls vorhanden. **w447-webasto** ist der XIAO und bleibt gekoppelt.
3. Zur App zurückkehren und **Neue PIN** wählen. Die App schließt über LoRa die alte Freigabe für alle Handys. Erst nach bestätigtem Ausschalten fordert sie eine neue Freigabe für sechs Stunden an. Bei fehlender Bestätigung zuerst die Funkverbindung prüfen.
4. Nach der Freigabe **Bluetooth direkt** wählen. Die App zeigt die PIN vor dem Kopplungsdialog an. In Android eingeben und auf die Bestätigung der Direktverbindung achten. Die PIN wird nicht auf dem Gerät gespeichert. Nach einem Prozessneustart vor dem ersten Koppeln gegebenenfalls erneut eine PIN anfordern.

Für ein T114-Firmwareupdate die Aufnahme beenden und die Freigabe unter **Bluetooth am T114 → Deaktivieren** schließen. Die Direktverbindung erfordert Bluetooth-Rechte am Smartphone. Die Bluetooth-Suche funktioniert unabhängig davon, ob das Update-Menü geöffnet wurde. Praxistest am Smartphone und T114 steht aus.

## Kompatibilität

[Android 0.22 und T114 R15](../R15.md) ergänzen die Bluetooth-Fehleranzeige und die Sensorprüfung bei einer kurzen Aufweckantwort. Der [Heizstart nach einer Abfrage](../R14.md) ist ab R14 verfügbar.

[Dauerhafte Aufnahme über LoRa oder Bluetooth](../R13.md) erfordert App 0.21 und T114 R13. Bei R12 bleibt die Aufnahme an das Bluetooth-Fenster gebunden. Der Praxistest steht aus.

Der Download aktualisiert ausschließlich die App. Für den regulären Betrieb ist die USB-Zuordnung ab Firmware R9 erforderlich. Das sechs Stunden gültige Direktfenster und die lesende Diagnose setzen R10 auf beiden Boards voraus. Beim Wechsel von R8 zuerst beide Boards per USB aktualisieren und das Paar neu einrichten. [Anleitung zu USB und Bluetooth](../R10.md) Die APK enthält keine Board-Firmware. Der Funkbetrieb mit echten Geräten, die Diagnose am Fahrzeug und die Installation auf einem Android-Telefon stehen noch zur Prüfung aus.

## Künftige Veröffentlichungen

Neue fertige App- und Firmwareversionen werden nach den Softwaretests als offizielle, öffentliche GitHub-Releases veröffentlicht. Dazu gehören der zugehörige Quellstand und Tag, die APK bei App-Updates, das signierte Paket und beide UF2-Dateien bei Firmwareupdates sowie SHA256SUMS.txt. Noch ausstehende Praxistests im Release deutlich nennen. Vor dem Hochladen auf private Schlüssel und persönliche Gerätekennungen prüfen. Anschließend die öffentlichen Downloads, Prüfsummen und die Updateerkennung der App prüfen.

Eine stabile APK unter dem Namen `AirTop-Mesh-0.28.apk` oder beispielsweise `AirTop-Mesh-0.28.1.apk` als Release-Datei hochladen. Der numerische Versionsname muss zum Dateinamen passen. Versionscode erhöhen, die Paketkennung `de.vito.fernwaerme` beibehalten und mit demselben privaten App-Schlüssel signieren. Ein lokaler Neubau mit neu erzeugtem Testschlüssel ist eine andere Signatur. Private Schlüssel gehören weder ins Repository noch in Release-Dateien.

Der Standardschalter für ein zusätzliches lokales Firmwarepaket ist deaktiviert. Für einen privaten Prüfstandsbau kann `Android/build.ps1` mit `-IncludeFirmware` aufgerufen werden. Niemals eine APK mit ungetesteter Fahrzeugfirmware veröffentlichen.

Für ein gemeinsames Release den Tag beispielsweise `r17-android-v0.28` nennen und das mit Revision 17 signierte Paket als `w447.ota` anhängen. Die App prüft die größte Firmware-Revision der letzten 30 stabilen Einträge getrennt von der APK-Version. Tags für reine Firmwareupdates können beispielsweise `r13` heißen.
