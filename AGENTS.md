# AGENTS.md for plexus-languages

Follow the [Plexus guide](https://github.com/codehaus-plexus/.github/blob/master/CONTRIBUTING.md). Keep one concern per PR. Show the failing and passing regression test. Discuss public API changes on the issue first. Report vulnerabilities privately.

- `BinaryModuleInfoParser` exists twice, in `plexus-java/src/main/java` and in `plexus-java/src/main/java9`. A change to one usually needs the other.
- `LocationManagerIT` runs the tests again against the packaged multi-release JAR, which `target/classes` cannot replace. It runs in every `mvn verify`, without a profile; `mvn test` skips it.
- `LocationManager` is available through injection and through `ServiceLoader`. Both `module-info.java` and `META-INF/services` declare the provider, so change them together.
- The JARs, descriptors and class files in `plexus-java/src/test/test-data` are fixtures that tests read by name; do not tidy or rebuild them.
- The usage pages are in `plexus-java/src/site/markdown`, not in the root module.

