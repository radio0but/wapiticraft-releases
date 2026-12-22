# Verify WapitiCraft / Vérifier WapitiCraft

Every public module release must name the exact source commit and JDK, contain the corresponding source (including Gradle instructions), publish the verified JAR and SHA256SUMS, and provide a trusted signature or provenance attestation. Never publish private resources or configuration.

Chaque version publique doit identifier le commit et le JDK exacts, fournir les sources correspondantes (compilation Gradle incluse), le JAR vérifié, SHA256SUMS, et une signature ou attestation de provenance fiable. Ne jamais publier les ressources privées.

## Building / Compilation
Use Microsoft OpenJDK 21.0.10+7-LTS and the committed Gradle wrapper (9.2.1). On Linux, from the public source repository:
```sh
export JAVA_HOME=/path/to/microsoft-jdk-21.0.10
./scripts/reproducible-release.sh <public-commit> ./verification-output
```
The script creates two independently extracted copies of the exact Git commit, disables Gradle build caching, and compares four JARs. It only creates a verified output if the SHA-256 hashes agree. It never uploads or deploys. Inspect the logs for errors, review corresponding source/licenses, and verify actual gameplay and client/server compatibility separately.

Le script reconstruit les quatre JARs dans deux copies indépendantes du commit, sans cache de compilation, et compare leurs empreintes. Il ne téléverse rien et ne déploie rien. La validation en jeu reste distincte.

## Integrity / Intégrité
Download SHA256SUMS and verify the signature/attestation using the official release's trusted public key or issuer. Then run:
```sh
sha256sum -c SHA256SUMS
```
Compare the downloaded JAR to the locally rebuilt matching module. An unsigned hash alone detects corruption, not who published a file. Never assume a third-party binary is safe merely because its listing links to source code.

## Build provenance / Provenance de compilation

The GitHub Actions verification workflow performs both independent builds before producing an artifact bundle. A separate job verifies the manifest and creates GitHub Artifact Attestations for the binaries, exact source archive and manifest. The workflow does not publish a GitHub Release, a CurseForge file or a server update. Pull requests only perform the build comparison.

Le workflow GitHub Actions compile deux fois le commit exact avant de produire un paquet de vérification. Une seconde tâche, séparée de la compilation, vérifie les empreintes et atteste les JAR, l'archive source et le manifeste. Il ne publie pas de release ni de mise à jour serveur.

For an attested official build, verify with the GitHub CLI:
```sh
gh attestation verify SHA256SUMS --repo radio0but/wapiticraft-releases
sha256sum -c SHA256SUMS
gh attestation verify path/to/module.jar --repo radio0but/wapiticraft-releases
```
Check that the attestation's workflow and source commit match the intended release. Only artifacts from an explicitly approved, verified run may be distributed; never substitute another binary afterwards. Existing releases are not retroactively attested.

Les deux wrappers et la distribution Gradle sont épinglés sur les SHA-256 publiés par [Gradle](https://gradle.org/release-checksums/). Les références des actions sont épinglées sur leurs commits. Les résultats de compilation sont des artefacts de vérification, pas des versions publiées.
