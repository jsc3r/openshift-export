# OpenShift-Exporter

OpenShift-Exporter saves the manifests of an OpenShift project locally. You can log in directly from the interactive shell or use an existing OpenShift session.

## Prerequisites

- Java 25 or later
- `oc` and `kubectl`, both available on your PATH
- Read permissions for the target OpenShift project
- For browser login, a version of `oc` supporting `--web` and `--auto-open-browser=false`, and a browser on the same computer

## Installation

**Using a prebuilt JAR:** Copy `oc-export.jar` into a directory of your choice and open a terminal there.

**Building from source:** You also need JDK 25 or later and Maven 3.9 or later. Run the following commands in the directory containing `pom.xml`.

```bash
mvn clean verify
mkdir -p ../oc-export-cli
cp target/oc-export.jar ../oc-export-cli/
cd ../oc-export-cli
```

## Starting the interactive shell

```bash
java -jar oc-export.jar
```

Once the `oc-export>` prompt appears, enter the following commands directly in the shell. If you are already logged in, you can skip the login step.

### Logging in

```text
login
```

Without a URL, `login` uses the API server of the active context. To use a different cluster or if no context is configured, specify the HTTPS address of the OpenShift API directly.

```text
login https://api.example.org:6443
```

Open the displayed login link in a browser on the same computer. After a successful login, the `oc-export>` prompt reappears. The login is stored by `oc` in your usual kubeconfig and may change the active context. Use `exit` to leave the shell without logging out.

### Exporting a project

First, check the current user and cluster and list the available projects.

```text
whoami
whoami --show-server
projects
```

Replace `my-project` with the project name.

```text
export -p my-project
```

To use a specific context, list the available contexts with `contexts` and select one for the export.

```text
contexts
export --context my-context --project my-project
```

### Comparing an export with the cluster

Start the shell from the directory containing the `export` folder. The comparison also works with an existing export; you do not need to export the project again.

```text
diff
```

Without options, `diff` uses the project from the manifests and the currently active context. If you specified a different context during the export, explicitly select that context for the comparison as well. Use `-p` to ensure that the export belongs to the expected project. If the project does not match, the comparison stops before querying the cluster.

```text
diff -c my-context -p my-project
help diff
```

Only `oc get` is used to access the cluster. When changes are detected, the affected field paths are displayed without their values. Missing resources, additional resources and resources that could not be checked are reported separately. To detect additional resources, the comparison considers listable resource types represented in the export. PVCs, Issuer, VaultAuth, VaultConnection and CA secrets are checked only by their exported names. If list permissions are missing, the program also attempts to fetch resources individually.

The resources included in `export/manifest/kustomization.yaml` are compared using the same cleanup rules as the export. A matching result does not guarantee that applying the manifests or syncing with Argo CD will leave the cluster unchanged.

### Logging out

```text
logout
```

This logs you out of the active OpenShift context. The shell remains open. Use `login` to log in again or `exit` to close the shell. A context selected with `-c` during an export applies only to that export.

### Command reference

| Usage | Description |
| --- | --- |
| `login [URL]` | Log in via a browser to the active cluster or the specified API address |
| `logout` | Log out of the active OpenShift context and keep the shell open |
| `whoami` | Show the logged-in user |
| `whoami --show-server` | Show the current API address |
| `projects` | List available projects |
| `project` | Show the current project |
| `contexts` | List contexts and indicate the active context |
| `export -p PROJECT [-c CONTEXT]` | Export and verify manifests |
| `diff [-c CONTEXT] [-p PROJECT]` | Compare an existing export with the cluster |
| `help [COMMAND]` | Show available commands or details for a specific command |
| `exit` | Exit the shell without logging out |

Each command has its own help. For example, `help logout`, `logout --help` and `logout -h` display the same description. Use `help export` to view all export options.

## Running commands without the shell

If you are already logged in, run either of the following commands directly in your terminal.

```bash
java -jar oc-export.jar -p my-project
java -jar oc-export.jar -c my-context -p my-project
```

You can also run the comparison directly from the terminal.

```bash
java -jar oc-export.jar diff
java -jar oc-export.jar diff --context my-context --project my-project
```

The direct comparison returns exit code `0` for a match, `1` for differences and `2` for errors or unchecked resources.

## Output and subsequent exports

The verified manifests are stored in `./export/manifest/` relative to the directory from which you launched the JAR. **An existing `export` directory will not be overwritten.** To export again, rename the existing directory or launch the shell from a new directory.

```bash
mkdir second-export
cd second-export
java -jar ../oc-export.jar
```

Review the exported files for sensitive data before sharing them or committing them to Git.
