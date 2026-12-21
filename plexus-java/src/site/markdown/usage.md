# LocationManager.resolvePaths

In order to use this class you must setup a `ResolvePathsRequest`, which requires a list of all the jars and output directories and the main module descriptor.

You start by using `ResolvePathsRequest.ofXXX`, where XXX is either Files, Paths or Strings. This way the Result will contain the same type of objects.

The `ResolvePathRequest` also contains:

* mainModuleDescriptor: the path or file of the main module descriptor, can either be `module-info.java` or `module-info.class`

* additionalModules: the modules that will be addedusing `-add-modules`

* jdkHome: the home of the JDK that derives the names of automatic modules from file names, when that is not the JDK running this code: a toolchain, or any JDK of Java 9 or later when the runtime is still Java 8. It does not select the Java release; `targetRelease` does.

* targetRelease: the Java release to resolve for, such as the `javac --release` value. It selects the `META-INF/versions/N` module descriptor of a multi-release jar or output directory and defaults to the version of the running JDK, whatever `jdkHome` is.

The `ResolvePathsResult` contains:

* mainModuleDescriptor: the module descriptor of the passed descriptor file.

* pathElements: as a map in the same order as provided by the request. Every entry has a matching moduledescriptor when available.

* classpathElements: all the pathElements which should end up on the classpath.

* modulepathElements: all the pathElements which should end up on the modulepath. Per entry you get the source of the modulename which is either the moduledescriptor, the manifestfile of the filename. This information can be used to warn users in case they use automatic modules, which module names are not reliable yet.

* pathExceptions: pathElements with their exception while trying to resolve it. Only pathElements with an exception are listed.

# JavaVersion

This is a String based, lazy-parsing implementation of a Java Version which can be used to compare versions. It's goal is to support to support the following patterns:

* [JEP 223: New Version-String Scheme](https://openjdk.java.net/jeps/223)
* [JEP 322: Time-Based Release Versioning](https://openjdk.java.net/jeps/322)

Additional features:

* `JavaVersion.JAVA_SPECIFICATION_VERSION` represents `System.getProperty( "java.specification.version" )`

* `JavaVersion.JAVA_VERSION` represents `System.getProperty( "java.version" )`

