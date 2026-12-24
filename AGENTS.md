# AGENTS.md for plexus-languages

The [Codehaus Plexus contributing guide](https://github.com/codehaus-plexus/.github/blob/master/CONTRIBUTING.md) covers the build, formatting, compatibility and pull requests. In short: one concern per pull request, a bug fix carries a test that fails without it, ask on the issue before changing public API, and report vulnerabilities privately. This file adds only what is easy to miss here.

- `BinaryModuleInfoParser` exists twice, in `plexus-java/src/main/java` and in `plexus-java/src/main/java9`. A change to one usually needs the other.
- `LocationManagerIT` runs the tests again against the packaged multi-release JAR, which `target/classes` cannot replace. It runs in every `mvn verify`, without a profile; `mvn test` skips it.
- `LocationManager` is available through injection and through `ServiceLoader`. Both `module-info.java` and `META-INF/services` declare the provider, so change them together.
- The JARs, descriptors and class files in `plexus-java/src/test/test-data` are fixtures that tests read by name; do not tidy or rebuild them.
- The usage pages are in `plexus-java/src/site/markdown`, not in the root module.

