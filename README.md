# Code-Metrics
Summary

Add four static analysis and coverage tools to the Maven build so every change is checked for style, likely defects, and test coverage. This is done locally with mvn verify first, then wired into the GitLab pipeline. We start in report-only mode, set a baseline, and tighten to enforcing gates in phases, so we don't block delivery on existing legacy findings.

Why we are doing this
Catch defects and risky patterns (null dereferences, resource leaks, mutable exposure, unsafe equals/hashCode) before code review and production.
Agree one consistent style and remove style debates from code reviews.
Make test coverage visible, so we know where we are weakly protected and can stop it eroding.
Give developers the same feedback locally as in CI, so the pipeline is a safety net and not the first place they see problems.
What each tool does
Tool	Analyses	Answers the question	Typical Maven phase
Checkstyle	Source code	"Does this follow our conventions?" (naming, imports, Javadoc, complexity, formatting)	validate (fails fast, no compile needed)
PMD (+ CPD)	Source code	"Is this poor practice or dead code?" (unused variables, empty catch blocks, overly complex methods, copy-paste duplication via CPD)	verify
SpotBugs	Compiled bytecode	"Is this probably a bug?" (null deref, resource leaks, concurrency and serialisation problems, optional security rules via the Find Security Bugs plugin)	verify (needs compiled classes)
JaCoCo	Test execution	"How much code do our tests actually exercise?" (line and branch coverage, plus a minimum threshold)	prepare-agent before tests, report and check at verify

The tools overlap a little, but each catches things the others miss. Checkstyle is about form, PMD about practice, SpotBugs about probable bugs, and JaCoCo about test effectiveness.

Approach

Introducing all four tools as hard failures on day one will break the build on legacy findings and the team will resent it. Work in phases:

Phase 1, Report only. Add the plugins to the parent POM pluginManagement and enable them in build, with failure disabled (failOnViolation=false or equivalent). Generate reports and record the baseline numbers (violations per tool, coverage %) on this ticket.
Phase 2, Tune. Trim the rulesets to what the team agrees is valuable. Suppress or exclude generated code, DTOs, and known false positives, each with a comment saying why. Aim for a ruleset we believe in, not the tool's default.
Phase 3, Gate on a ratchet. Turn on failing checks at the current baseline, or fix the small number of high-severity findings first. Set the JaCoCo minimum at roughly today's coverage, rounded down. Thresholds then only move up, never down.
Phase 4, Tighten (future tickets). Raise thresholds gradually and pay down findings by module.
Technical guidance

Put plugin versions in <properties> and plugin configuration in the parent POM's <pluginManagement>, so all modules inherit it. Keep rule files in the repo, for example config/checkstyle/, config/pmd/ and config/spotbugs/, so they are version-controlled and reviewed like code. Pin to the current stable release of each plugin at implementation time (check Maven Central). Don't use LATEST or RELEASE.

Checkstyle (runs early on source):

xml
<plugin>
  <artifactId>maven-checkstyle-plugin</artifactId>
  <version>${maven-checkstyle-plugin.version}</version>
  <dependencies>
    <!-- Override the engine version bundled with the plugin -->
    <dependency>
      <groupId>com.puppycrawl.tools</groupId>
      <artifactId>checkstyle</artifactId>
      <version>${checkstyle.version}</version>
    </dependency>
  </dependencies>
  <configuration>
    <configLocation>config/checkstyle/checkstyle.xml</configLocation>
    <suppressionsLocation>config/checkstyle/suppressions.xml</suppressionsLocation>
    <includeTestSourceDirectory>true</includeTestSourceDirectory>
    <consoleOutput>true</consoleOutput>
    <violationSeverity>error</violationSeverity>
  </configuration>
  <executions>
    <execution>
      <id>checkstyle</id>
      <phase>validate</phase>
      <goals><goal>check</goal></goals>
    </execution>
  </executions>
</plugin>

Don't adopt sun_checks.xml as-is, because it is extremely noisy. Start from google_checks.xml or a trimmed custom file.

PMD and CPD:

xml
<plugin>
  <artifactId>maven-pmd-plugin</artifactId>
  <version>${maven-pmd-plugin.version}</version>
  <configuration>
    <rulesets><ruleset>config/pmd/ruleset.xml</ruleset></rulesets>
    <printFailingErrors>true</printFailingErrors>
    <failurePriority>2</failurePriority>
  </configuration>
  <executions>
    <execution>
      <phase>verify</phase>
      <goals><goal>check</goal><goal>cpd-check</goal></goals>
    </execution>
  </executions>
</plugin>

SpotBugs:

xml
<plugin>
  <groupId>com.github.spotbugs</groupId>
  <artifactId>spotbugs-maven-plugin</artifactId>
  <version>${spotbugs-maven-plugin.version}</version>
  <configuration>
    <effort>Max</effort>
    <threshold>Medium</threshold>
    <excludeFilterFile>config/spotbugs/exclude.xml</excludeFilterFile>
    <xmlOutput>true</xmlOutput>
  </configuration>
  <executions>
    <execution>
      <phase>verify</phase>
      <goals><goal>check</goal></goals>
    </execution>
  </executions>
</plugin>

Consider adding the Find Security Bugs plugin as a <plugin> dependency of SpotBugs later. It adds security-focused detectors.

JaCoCo:

xml
<plugin>
  <groupId>org.jacoco</groupId>
  <artifactId>jacoco-maven-plugin</artifactId>
  <version>${jacoco.version}</version>
  <executions>
    <execution>
      <id>prepare-agent</id>
      <goals><goal>prepare-agent</goal></goals>
    </execution>
    <execution>
      <id>report</id>
      <phase>verify</phase>
      <goals><goal>report</goal></goals>
    </execution>
    <execution>
      <id>check</id>
      <phase>verify</phase>
      <goals><goal>check</goal></goals>
      <configuration>
        <rules>
          <rule>
            <element>BUNDLE</element>
            <limits>
              <limit>
                <counter>LINE</counter>
                <value>COVEREDRATIO</value>
                <minimum>${jacoco.minimum.line}</minimum>
              </limit>
            </limits>
          </rule>
        </rules>
      </configuration>
    </execution>
  </executions>
</plugin>

Known gotchas to check:

Surefire argLine: if Surefire or Failsafe sets <argLine>, it must include @{argLine} or the JaCoCo agent is silently dropped and coverage reads 0%.
Integration tests: if we use Failsafe, add prepare-agent-integration and merge or report on both execution data files.
Multi-module builds: use report-aggregate (or a dedicated coverage module) for a combined figure.
Exclusions: exclude generated code, config classes, and DTOs from coverage and analysis, using the same list across tools where possible.
Local escape hatches: the standard skip flags (-Dcheckstyle.skip, -Dpmd.skip, -Dspotbugs.skip, -Djacoco.skip) are fine for local iteration. They must not be used in CI.
GitLab pipeline alignment

Design the Maven config so that the pipeline is just mvn -B verify. No tool-specific logic should live only in .gitlab-ci.yml. Then the local and CI results are identical.

Recommendations for the pipeline work (here, or in a follow-up ticket):

Run on merge request events and on the default branch.
Cache the local Maven repository (-Dmaven.repo.local=$CI_PROJECT_DIR/.m2/repository and a cache: on .m2/repository).
Publish reports as job artifacts with when: always, so failures can be investigated: target/site/jacoco/, target/checkstyle-result.xml, target/pmd.xml, target/cpd.xml, target/spotbugsXml.xml.
Publish test results with artifacts:reports:junit.
Show coverage on the merge request: GitLab reads a percentage from the job log via the coverage: regex. A simple approach is to print a summary from JaCoCo's CSV:
yaml
verify:
  stage: test
  script:
    - mvn -B verify
    - |
      awk -F, 'NR>1 {m+=$8; c+=$9} END {printf "Total coverage: %.1f%%\n", 100*c/(m+c)}' \
        target/site/jacoco/jacoco.csv
  coverage: '/Total coverage: (\d+(?:\.\d+)?)%/'
  artifacts:
    when: always
    reports:
      junit: target/surefire-reports/TEST-*.xml
    paths:
      - target/site/jacoco/
      - target/checkstyle-result.xml
      - target/pmd.xml
      - target/spotbugsXml.xml
Optional later: GitLab's native coverage visualisation (Cobertura format) and Code Quality widget (CodeClimate JSON) need converters from JaCoCo, Checkstyle, PMD and SpotBugs output. Evaluate whether the extra tooling is worth it.
Consider a fast "lint" job (mvn validate, which runs Checkstyle) ahead of the full build, so style failures return in seconds.
Consideration: SonarQube may replace much of this

If the project has access to SonarQube (or SonarCloud), part of this ticket may be better delivered through it. Please check with the platform or DevOps team before starting the pipeline work.

Area	Sonar equivalent	Notes
JaCoCo	Keep. Sonar doesn't measure coverage itself.	Sonar imports the JaCoCo XML report (sonar.coverage.jacoco.xmlReportPaths). The JaCoCo setup above is needed either way.
PMD, SpotBugs, Checkstyle	Sonar's built-in Java analyser covers most of the same ground (bugs, code smells, security hotspots).	Sonar can also import their reports as external issues, so the tools can coexist, but running all of them is redundant and gives duplicated findings.
Quality gate	"Clean as You Code" gates on new code only.	This is a real advantage for legacy code: we gate new and changed code without a baseline or ratchet.
MR integration	GitLab merge request decoration and branch analysis.	Check the edition. Branch and MR analysis is not in the free Community Build. It needs Developer Edition or above.
Dashboards and history	Trends, technical debt estimates, security reports.	Maven plugins give per-build reports only, with no history.
Local feedback	Needs SonarLint in the IDE.	Maven plugins work offline with just mvn verify.

Suggested decision rule:

Sonar available with MR analysis: implement JaCoCo, and have the pipeline run mvn verify sonar:sonar. Keep Checkstyle only if we want strict formatting rules Sonar doesn't enforce. Treat PMD and SpotBugs as optional, or drop them if they duplicate Sonar findings. Reduce scope accordingly.
Sonar available but no MR analysis (Community Build): implement all four tools for MR feedback and use Sonar for trend dashboards on the main branch.
Sonar not available or not planned: implement the full scope in this ticket.

Whichever route we take, the Maven-based setup is worth having, since it is tool-independent and gives fast local feedback.

Acceptance criteria
[ ] Checkstyle, PMD (including CPD), SpotBugs and JaCoCo are configured in the parent POM with versions in properties and rule files under config/ in the repo.
[ ] mvn clean verify runs all four tools locally and produces reports under target/.
[ ] Baseline results (findings per tool, overall line and branch coverage) are recorded on this ticket.
[ ] Generated code and agreed false positives are excluded, each with a documented reason.
[ ] Phase 3 gates are enabled at baseline, or a follow-up ticket exists with a date to do so.
[ ] Surefire/Failsafe argLine and any multi-module aggregation have been verified, so that reported coverage is non-zero and credible.
[ ] The GitLab pipeline runs mvn -B verify on merge requests, publishes reports as artifacts, and shows the coverage percentage on the merge request. (Delivered here, or via a linked ticket if the pipeline isn't ready yet.)
[ ] A short developer guide (README or wiki) explains how to run each tool, read the reports, suppress a false positive properly, and what the thresholds are.
[ ] A decision on SonarQube is recorded here, with its effect on scope.
Out of scope
Fixing all existing violations (to be raised as separate, prioritised tickets).
Setting aspirational coverage targets (e.g. 80%+).
Writing new tests solely to raise coverage, beyond whatever is needed to make the JaCoCo configuration verifiable.
Dependency vulnerability scanning (OWASP Dependency-Check or GitLab Dependency Scanning), which is a separate concern.
Risks and notes
Build time: SpotBugs and PMD add build time, perhaps a minute or more on larger modules. Measure and report the before and after, and keep fast checks early in the pipeline.
False positives: suppressions need a comment explaining why, and should be as narrow as possible (specific class or method, not a package or a whole rule).
Threshold drift: gates set once and never reviewed go stale, so schedule a periodic review.
Tool and JDK compatibility: SpotBugs and Checkstyle must support our Java version, so verify this when choosing versions.
Suggested sub-tasks
Parent POM: add plugin management and properties (report-only).
Create Checkstyle, PMD and SpotBugs rule and exclusion files, with agreed baseline rules.
Configure JaCoCo (unit and integration tests, argLine handling, aggregation).
Record baseline and agree phase 3 thresholds with the team.
GitLab CI job, caching, artifacts and coverage badge.
Developer documentation.
SonarQube availability check and decision.
References
Checkstyle: https://checkstyle.org and https://maven.apache.org/plugins/maven-checkstyle-plugin/
PMD: https://pmd.github.io and https://maven.apache.org/plugins/maven-pmd-plugin/
SpotBugs: https://spotbugs.github.io
JaCoCo: https://www.jacoco.org/jacoco/trunk/doc/maven.html
GitLab test coverage visualisation and CI/CD artifacts documentation
