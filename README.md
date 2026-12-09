# Ski Tracker (Android)

Misst beim Skifahren die **echte 3D-Geschwindigkeit entlang des Hangs**, Max-/Durchschnittsspeed, Hangneigung, Höhe, Höhenmeter, Strecke, Anzahl Abfahrten und G-Kraft. Läuft im Hintergrund (Handy in der Tasche), loggt alles als CSV.

## Warum nicht einfach GPS-Speed?
Die GPS-Geschwindigkeit (Doppler) ist **nur horizontal**. Auf 30° Gefälle ist die echte Geschwindigkeit ~15 % höher, auf 40° ~30 %.
Lösung hier: **v = √(v_horizontal² + v_vertikal²)**
- **v_horizontal**: GPS-Doppler (sehr genau, ±0,2 m/s, unabhängig von der Neigung des Handys)
- **v_vertikal**: Kalman-Filter aus **Barometer** (Höhe) + **Beschleunigungssensor** projiziert auf die Schwerkraftachse (schnelle Reaktion) inkl. Bias-Schätzung. Das Gyroskop wird nur indirekt genutzt, um die Schwerkraftrichtung zu bestimmen – nicht zum Aufintegrieren.

## Build
Repo auf GitHub hochladen → Tab **Actions** → „Build APK“ → Artifact `SkiTracker-apk` herunterladen → installieren.

## Hinweise
- Beim Start Standort + Benachrichtigungen erlauben, Akku-Optimierung für die App am besten ausschalten.
- Ohne Barometer wird die (ungenauere) GPS-Höhe verwendet.
- Fahrtwind erzeugt Staudruck am Barometer – Handy in einer geschlossenen Innentasche liefert die besten Werte.

## Version 2 – Karte
- **Karte** mit Route, Farbverlauf nach Geschwindigkeit (blau → grün → gelb → rot), Start/Ziel und Markierung der Höchstgeschwindigkeit
- **Finger über die Linie** (oder über das Höhenprofil unten) zeigt die Daten an genau diesem Punkt
- Kartenstile **Topo / Satellit / Dunkel**, optional **Pistenlayer** (OpenSnowMap)
- **Höhen- & Geschwindigkeitsprofil** synchron mit der Karte
- **Satelliten** (genutzt/sichtbar, Systeme, Signalstärke) und **geschätzte Genauigkeit** (horizontal, vertikal, Speed) – schon vor dem Start sichtbar
- **Fahrten-Verlauf** mit Zusammenfassung, Teilen und Löschen
