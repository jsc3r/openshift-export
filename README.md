# OpenShift-Exporter

Mit dem OpenShift-Exporter speicherst du die Manifeste eines OpenShift-Projekts lokal. Du kannst dich direkt in der interaktiven Shell anmelden oder eine bestehende OpenShift-Anmeldung verwenden.

## Voraussetzungen

- Java 25 oder neuer
- `oc` und `kubectl`, beide im Terminal aufrufbar
- Leserechte für das gewünschte OpenShift-Projekt
- Für den Browser-Login eine `oc`-Version mit `--web` und `--auto-open-browser=false` sowie ein Browser auf demselben Rechner

## Installation

**Mit fertiger JAR** kopierst du `oc-export.jar` in ein Verzeichnis deiner Wahl und öffnest dort ein Terminal.

**Aus dem Quellcode** benötigst du zusätzlich ein JDK ab Version 25 und Maven 3.9 oder neuer. Führe im Verzeichnis der `pom.xml` folgende Befehle aus.

```bash
mvn clean verify
mkdir -p ../oc-export-cli
cp target/oc-export.jar ../oc-export-cli/
cd ../oc-export-cli
```

## Interaktive Shell starten

```bash
java -jar oc-export.jar
```

Sobald `oc-export>` erscheint, gib die folgenden Befehle direkt in der Shell ein. Wenn du bereits angemeldet bist, kannst du den Login überspringen.

### Anmelden

```text
login
```

Ohne URL verwendet `login` den API-Server des aktiven Kontexts. Für einen anderen Cluster oder ohne eingerichteten Kontext gib die HTTPS-Adresse der OpenShift-API direkt an.

```text
login https://api.example.org:6443
```

Öffne den angezeigten Anmeldelink im Browser auf demselben Rechner. Nach erfolgreicher Anmeldung erscheint wieder `oc-export>`. Die Anmeldung wird von `oc` in deiner üblichen Kubeconfig gespeichert und kann den aktiven Kontext ändern. Mit `exit` verlässt du die Shell, die Anmeldung bleibt bestehen.

### Projekt exportieren

Prüfe zuerst Benutzer und Cluster und zeige die verfügbaren Projekte an.

```text
whoami
whoami --show-server
projects
```

Ersetze `mein-projekt` durch den Projektnamen.

```text
export -p mein-projekt
```

Für einen bestimmten Kontext kannst du die verfügbaren Namen mit `contexts` anzeigen und einen davon für den Export auswählen.

```text
contexts
export --context mein-kontext --project mein-projekt
```

### Export mit dem Cluster vergleichen

Starte die Shell in dem Verzeichnis, das den Ordner `export` enthält. Der Vergleich funktioniert auch mit einem bereits vorhandenen Export. Ein erneuter Export ist dafür nicht nötig.

```text
diff
```

Ohne Optionen verwendet `diff` das Projekt aus den Manifesten und den aktuell aktiven Kontext. Hast du beim Export einen anderen Kontext angegeben, wähle ihn auch beim Vergleich ausdrücklich aus. Mit `-p` kannst du zusätzlich sicherstellen, dass der Export zum erwarteten Projekt gehört. Bei einer Abweichung bricht der Vergleich vor der Clusterabfrage ab.

```text
diff -c mein-kontext -p mein-projekt
help diff
```

Für den Clusterzugriff wird nur `oc get` verwendet. Bei Änderungen siehst du die betroffenen Feldpfade ohne Werte. Fehlende Ressourcen, zusätzliche Ressourcen und nicht prüfbare Objekte werden getrennt aufgeführt. Für zusätzliche Objekte berücksichtigt der Vergleich die im Export vertretenen, auflistbaren Ressourcentypen. PVCs, Issuer, VaultAuth, VaultConnection und CA-Secrets werden nur anhand der exportierten Namen geprüft. Fehlen Listenrechte, versucht das Programm ebenfalls den Einzelabruf.

Verglichen werden die in `export/manifest/kustomization.yaml` eingebundenen Ressourcen nach denselben Bereinigungsregeln wie beim Export. Ein übereinstimmendes Ergebnis garantiert keinen änderungsfreien Apply oder Argo-CD-Sync.

### Abmelden

```text
logout
```

Damit meldest du dich im aktiven OpenShift-Kontext ab. Die Shell bleibt geöffnet. Du kannst dich mit `login` erneut anmelden oder mit `exit` die Shell schließen. Ein beim Export mit `-c` gewählter Kontext gilt nur für diesen Export.

### Befehlsübersicht

| Aufruf | Beschreibung |
| --- | --- |
| `login [URL]` | Browser-Anmeldung am aktiven Cluster oder an der angegebenen API-Adresse |
| `logout` | Im aktiven OpenShift-Kontext abmelden und die Shell geöffnet lassen |
| `whoami` | Angemeldeten Benutzer anzeigen |
| `whoami --show-server` | Aktuelle API-Adresse anzeigen |
| `projects` | Verfügbare Projekte auflisten |
| `project` | Aktuelles Projekt anzeigen |
| `contexts` | Kontexte auflisten und aktiven Kontext anzeigen |
| `export -p PROJEKT [-c KONTEXT]` | Manifeste exportieren und prüfen |
| `diff [-c KONTEXT] [-p PROJEKT]` | Vorhandenen Export mit dem Cluster vergleichen |
| `help [BEFEHL]` | Übersicht oder Details zu einem Befehl anzeigen |
| `exit` | Shell beenden, Anmeldung beibehalten |

Für jeden Befehl gibt es eine eigene Hilfe. Zum Beispiel liefern `help logout`, `logout --help` und `logout -h` dieselbe Beschreibung. Mit `help export` siehst du alle Exportoptionen.

## Direktaufruf ohne Shell

Bei bestehender Anmeldung genügt einer der beiden Aufrufe im normalen Terminal.

```bash
java -jar oc-export.jar -p mein-projekt
java -jar oc-export.jar -c mein-kontext -p mein-projekt
```

Der Vergleich kann auch direkt im Terminal aufgerufen werden.

```bash
java -jar oc-export.jar diff
java -jar oc-export.jar diff --context mein-kontext --project mein-projekt
```

Der direkte Vergleich liefert Exit-Code `0` bei Übereinstimmung, `1` bei Unterschieden und `2` bei Fehlern oder ungeprüften Ressourcen.

## Ausgabe und erneuter Export

Die geprüften Manifeste liegen unter `./export/manifest/` im Verzeichnis, aus dem du die JAR gestartet hast. **Ein vorhandener Ordner `export` wird nicht überschrieben.** Für einen weiteren Export kannst du den bisherigen Ordner umbenennen oder die Shell in einem neuen Verzeichnis starten.

```bash
mkdir zweiter-export
cd zweiter-export
java -jar ../oc-export.jar
```

Prüfe die exportierten Dateien vor der Weitergabe oder einem Git-Commit auf vertrauliche Daten.
