# Takeaways for Next Projects

> Herbruikbaar draaiboek voor autonome softwareontwikkeling met Codex Cloud. Gebaseerd op LogicLabs, 26 december 2026. Projectspecifieke versies en paden zijn voorbeelden, geen universele vereisten.

## 1. Begin met een werkende ontwikkelomgeving

- Gebruik de interactieve Cloud environment setup, indien beschikbaar, in plaats van alleen een installatiescript in instellingen te plakken.
- Laat de setupagent de repository, buildconfiguratie en vereiste toolchains inspecteren.
- Installeer uitsluitend benodigde dependencies; warm relevante caches eenmalig op.
- Gebruik vastgezette versies, officiële downloads en gecontroleerde SHA-256-checksums. Controleer ook of de gekozen versies nog beveiligingsupdates ontvangen.
- Maak provisioning idempotent: hergebruik geldige installaties en archives; herstel ontbrekende tools zonder dubbele downloads.
- Bewaar tools en caches buiten de getrackte repository, op locaties die voor de runtimegebruiker schrijfbaar zijn.
- Vertrouw niet op tijdelijke exports uit het installatiescript: configureer runtimevariabelen en startup-instructies consistent.
- Gebruik de vertrouwde systeemcertificaten en ondersteunde proxyconfiguratie; schakel TLS-verificatie nooit uit.

## 2. Publicatie is geen bewijs van persistentie

Een succesvolle setupbuild bewijst niet dat nieuwe taken dezelfde bestanden, rechten of netwerktoegang hebben.

1. Test de installatie in de setupomgeving.
2. Test herstel met ontbrekende toolchain onder dezelfde niet-geprivilegieerde gebruiker als de ontwikkelagent.
3. Test een echte toegestane download en checksumcontrole, niet alleen een simulatie.
4. Test een tweede uitvoering zonder downloads.
5. Laat de agent de opgeslagen installatie- en startupconfiguratie teruglezen.
6. Review, save en publish de omgeving.
7. Start een nieuwe taak in die omgeving en verifieer de toolchain opnieuw.
8. Begin pas met ontwikkeling wanneer de noodzakelijke controles slagen.

## 3. Diagnose bij ontbrekende tools

Controleer eerst de feiten, niet opnieuw blind installeren:

```bash
pwd
id
cat /etc/os-release
printf 'JAVA_HOME=%s\n' "${JAVA_HOME:-}"
printf 'GRADLE_USER_HOME=%s\n' "${GRADLE_USER_HOME:-}"
command -v java || true
command -v javac || true
java -version
javac -version
ls -ld "$JAVA_HOME" "$GRADLE_USER_HOME"
test -w "$GRADLE_USER_HOME" && echo 'Gradle cache writable'
```

Controleer vanuit de echte repositorymap ook `git status --short`, `git rev-parse HEAD`, `git branch --show-current` en het bestaan van het preflight-script. Een tijdelijke branchnaam zoals `work` is niet noodzakelijk fout; de basiscommit is doorslaggevend.

- Java-runtime aanwezig maar javac afwezig: volledige JDK ontbreekt.
- JAVA_HOME aanwezig maar map afwezig: configuratie is doorgegeven, installatie niet aangetoond.
- Setup-marker ontbreekt: scriptuitvoering of bestandsoverdracht is onbevestigd; dit bewijst niet welke van beide faalde.
- Cache niet schrijfbaar: kies een schrijfbare locatie en verifieer die als runtimegebruiker.
- Dependencyresolutie faalt: controleer netwerk, proxy, trust-store en artifact voordat je opnieuw probeert.
- Geen root/sudo: gebruik rootloze provisioning; geen apt-get, chown of privileged directories tijdens runtimeherstel.
- Na een gerichte herstelpoging zonder resultaat: registreer bewijs en escaleer naar support in plaats van eindeloos nieuwe taken te starten.

## 4. Permanente agentinstructies in AGENTS.md

Leg projectregels eenmaal vast, niet in iedere prompt:

- DEVELOPMENT standaard: functionele features eerst, alleen relevante tests en dependencies.
- INTEGRATION: volledige verplichte regressie, platformbuilds en runtimevalidatie op de exacte merge-kandidaat; herstel fouten vóór merge.
- Silent Execution Mode: geen routinecommentaar, plannen, commandonarratie of herhaalde samenvattingen; communiceer bij noodzakelijke toestemming, kritieke blokkades en afronding. Streef naar een eindrapport van maximaal 50 woorden, tenzij essentiële informatie meer vereist.
- Beperk tooloutput, zoek gericht, lees relevante bestanden en hergebruik geldig testbewijs. Bewaar volledige logs voor diagnose, toon alleen relevante fragmenten.
- Eén gerichte herstelpoging per blocker; werk verder aan onafhankelijke taken indien mogelijk.
- Checkpoint vroeg, commit kleine coherente wijzigingen en synchroniseer veilig. Reserveer capaciteit voor overdracht.
- Houd een centrale backlog, requirements en development-status bij. Noteer testresultaten, commit-SHA, blockers en volgende actie.
- Respecteer branch-, CI- en mergebeleid; nooit force-push of ongeautoriseerde wijzigingen aan main.

Minder gegenereerde tekst kan outputtokens besparen, maar systeemmeldingen, interne reasoning en toolverwerking verdwijnen niet. Besparing is niet gemeten.

## 5. Parallelle agents

Begin met één implementatieagent totdat de omgeving bewezen werkt. Gebruik aanvullende read-only agents voor onafhankelijke code-audits of testanalyse. Meerdere schrijvende agents vereisen expliciet toegestane geïsoleerde branches, afgebakende taken, eigenaarschap en integratiecoördinatie. Parallelisme kan doorlooptijd verkorten maar totaalverbruik verhogen.

## 6. Herbruikbare prompts

### Environment setup / herstel

```text
Prepare a reusable cloud development environment for this repository.
Inspect AGENTS.md and the required toolchains. Use pinned, checksum-verified
artifacts and idempotent rootless provisioning in runtime-writable locations.
Configure consistent runtime paths, caches, proxy and trusted certificates.
Actually test recovery with missing tools as the unprivileged runtime user,
including a real permitted download and a second run without downloads.
Run a focused smoke test. Save and read back the environment configuration.
Do not modify tracked files or trigger CI. Report evidence and blockers only.
```

### Nieuwe ontwikkeltaak

```text
Safely synchronize the authorized feature branch, preserving existing work.
Read the latest AGENTS.md. Verify the published toolchain and preflight once;
reuse verified caches and the configured rootless recovery mechanism.
Resume the latest checkpoint and highest-priority unblocked features.
Use DEVELOPMENT and Silent Execution Mode. Run focused tests, defer unrelated
full builds until integration, and checkpoint and synchronize early.
No routine narration. Respect all branch, CI and merge restrictions.
```

## 7. LogicLabs: concrete case en status

- Repository: HarounMinhas/LogicLabs; feature/electronics-simulator; draft PR #1; laatst gemeld checkpoint `3bd674b`.
- Setupagent rapporteerde JDK 17, Gradle 8.14, Android SDK 35, debug APK en 545 geslaagde testuitvoeringen zonder failures/skips. Dit bewijs geldt voor de setupcheckout, niet automatisch de feature-branch.
- Geen emulator/device-test; optionele NDK ontbrak. Native validatie blijft nodig wanneer relevant.
- Herhaalde publicaties gaven variabelen door maar de JDK-bestanden ontbraken in nieuwe taken. De precieze oorzaak van bestandspersistentie is niet vastgesteld.
- Laatste correctie: Temurin 17.0.12+7 onder `/workspace/.logiclabs-tools/temurin-17.0.12`, Gradle-cache `/workspace/.gradle`. Setupagent rapporteerde echte download met pinned SHA-256, installatie als uid 1000, succesvolle java/javac en compilatie, en hergebruik zonder download. Geen sudo, apt-get of chown.
- Laatste correctie is opgeslagen als draft; publicatie en verificatie in een nieuwe taak zijn nog niet bevestigd. De eerder gemelde rootafhankelijke herstelopdracht kon niet worden geïdentificeerd.
- GitHub Actions blijft voor dit project gepauzeerd; geen nieuwe workflows starten zonder toestemming. Main blijft ongewijzigd.

## 8. Referenties voor toekomstige projecten

Controleer bij een nieuw project de actuele officiële documentatie; interfaces en omgevingsgedrag kunnen wijzigen.

- OpenAI Help Center: https://help.openai.com/
- OpenAI Codex-documentatie: https://developers.openai.com/codex/
- Eclipse Adoptium: https://adoptium.net/
- Gradle: https://docs.gradle.org/
- Android SDK: https://developer.android.com/tools

Kernregel: **bewijs dat een nieuwe, normale agentsessie kan ontwikkelen voordat je meerdere agents of langdurige taken start.**

## 9. Maak de repository zelfvoorzienend (fallback voor cloudprovisioning)

**Een vooraf ingerichte cloudomgeving is een versnelling, geen noodzakelijke voorwaarde voor ontwikkeling.** Bewaar de herstelprocedure versiebeheerd in de repository, zodat een nieuwe agent niet afhankelijk is van ontoegankelijke startup-instructies of een eerder setupgesprek.

- Gebruik `scripts/setup-cloud.sh` voor rootloze, idempotente installatie van ontbrekende toolchains; pin officiële archives en onafhankelijk geverifieerde SHA-256-checksums.
- Gebruik `scripts/cloud-env.sh` om geldige bestaande installaties en schrijfbare caches te detecteren en verouderde JAVA_HOME, PATH en GRADLE_USER_HOME te corrigeren. Exporteer de effectieve waarden in de shell die de build uitvoert.
- Laat `scripts/preflight.sh` bij een ontbrekende vereiste toolchain een begrensde herstelpoging uitvoeren (of expliciet verwijzen naar het uitvoerbare herstelcommando). Provision uitsluitend wat de taak nodig heeft.
- Installeer buiten getrackte bestanden in een runtime-schrijfbare locatie. Geen sudo, apt-get, chown, geprivilegieerde mappen of uitgeschakelde TLS-verificatie. Hergebruik geverifieerde archives; voorkom gedeeltelijke installaties en gelijktijdige cacheconflicten.
- Leg de procedure en het exacte startcommando vast in AGENTS.md. Houd cloud-startup dun: laat deze dezelfde repositoryscripts aanroepen in plaats van een tweede onafhankelijke implementatie te onderhouden.
- Test als normale niet-geprivilegieerde agent: ontbrekende JDK, echte toegestane download, checksum, java/javac, minimale compilatie, preflight en tweede uitvoering zonder downloads. Verifieer vervolgens in een verse taak en voer gerichte projecttests uit.
- Bij een blijvende infrastructuurblokkade: registreer concrete fout, effectieve paden, gebruikersrechten en netwerkbeperkingen; escaleer het cloudprobleem afzonderlijk. Vermijd eindeloze setupcycli.

### Aanvullende LogicLabs-observatie

Bij checkpoint `e1d0bc9` rapporteerde een nieuwe taak opnieuw een ontbrekende JDK 17, ontoegankelijke rootloze herstel-instructies en afwijkende JAVA_HOME/GRADLE_USER_HOME. C-03 bleef daardoor ongeverifieerd. De oorzaak van de configuratieoverdracht is niet vastgesteld. De repositorygebonden fallback is aanbevolen, maar de implementatie en werking ervan zijn op dit moment nog niet bevestigd.

### Herbruikbare herstelprompt

```text
Inspect the existing repository provisioning, environment and preflight scripts.
Do not depend on inaccessible cloud startup instructions.
Implement repository-contained rootless recovery using official pinned,
independently SHA-256-verified artifacts in runtime-writable directories.
Detect and reuse valid tools and writable caches; correct stale environment
variables. Preserve TLS and proxy settings. Never require root or sudo.
Test missing-tool recovery as the actual runtime user, including a real
download if needed, compilation, preflight and a repeat without downloads.
Document the executable recovery command in AGENTS.md and checkpoint safely.
Resume focused development tests. Respect branch, CI and merge restrictions.
```
