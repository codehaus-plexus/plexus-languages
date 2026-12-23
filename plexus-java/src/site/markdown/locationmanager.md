The plexus-java library is created to have a solution for common activities, so this business logic doesn't have to be maintained at multiple places. The first provided feature was the `LocationManager` to analyze module descriptors and to decide which jars should end up on the modulepath and which on the classpath. The name was based on the [javax.tools.JavaFileManager.Location](https://docs.oracle.com/javase/10/docs/api/javax/tools/JavaFileManager.Location.html).

The library requires Java 8 to run, but contains optimized code for Java 9. By requiring Java 8 it was much easier to embed this library in several other projects.

This jar is a multi release jar (aka MRJAR), because it contains 2 implementations for the `BinaryModuleInfoParser`. If the Java runtime is 9 or above, the `java.lang.module.ModuleDescriptor` is used to read the `module-info.class`. If the runtime is Java 8, then the hand-written `ModuleInfoClassParser` is used to read the module descriptor. The `ModuleInfoClassParser` is also used on every runtime when `setJdkHome` is set: that JDK may be newer than the runtime, whose `java.lang.module.ModuleDescriptor` rejects a `module-info.class` with a class file version newer than its own, while the `ModuleInfoClassParser` does not check that version. For the same reason, `LocationManager.parseModuleDescriptor` always reads a `module-info.class` with the `ModuleInfoClassParser`.

When extracting the automatic module name based on the name of the file, it is a little bit more complex. The result must be precise, so the only way to solve this is by calling Java 9 code, either from the runtime or by calling the JDK provided via `ResolvePathsRequest.setJdkHome`.

# Methods

The `LocationManager` has three methods:

- `resolvePaths(ResolvePathsRequest)` decides for a collection of jars and output directories which ones belong on the modulepath and which on the classpath. The rest of this page describes it.

- `resolvePath(ResolvePathRequest)` resolves the module name of a single jar or output directory, and where that name comes from. It follows the name resolution order of phase 1.

- `parseModuleDescriptor` reads one `module-info.java` or `module-info.class`, given as a `File`, `Path` or `String`. It reads exactly that file. In contrast, `resolvePaths` takes a `module-info.class` passed to `setMainModuleDescriptor` as a reference to its directory: if that file does not exist, it reads the versioned descriptor for the target release.

# Request

The `LocationManager.resolvePaths()` only has one argument, `ResolvePathsRequest`. If there is more data required, the request will be extended so the method signature of `resolvePaths` will stay the same.

There are 3 ways to create a `ResolvePathsRequest`:

- `ResolvePathsRequest.ofFiles(Collection<File>)`

- `ResolvePathsRequest.ofPaths(Collection<Path>)`

- `ResolvePathsRequest.ofStrings(Collection<String>)`

As argument you pass all the archives and/or outputDirectories specified to build the project.

Additional methods are:

- `setAdditionalModules`, in case the consumer wants to use `--add-modules`

- `setIncludeAllProviders`, in general would only be used at runtime, not during compile or test. In case `uses` is used, all modules with matching `provides` are added as well.

- `setIncludeStatic`, to also follow the `requires static` of the modules that the main module requires. Those of the main module itself, and every `requires static transitive`, are always followed

- `setJdkHome`, the JDK that derives the names of automatic modules from file names. It should point to Java 9 or above in case the runtime of this library is Java 8, or to the toolchain JDK. It does not select the Java release, see `setTargetRelease`

- `setMainModuleDescriptor`, which can either be a `module-info.java` or `module-info.class`

- `setModuleDescriptor`, an already resolved `JavaModuleDescriptor` of the main module, used when `setMainModuleDescriptor` is not set

- `setTargetRelease`, the Java release to resolve for, such as the `javac --release` value. It selects the `META-INF/versions/N` module descriptor of a multi-release jar or output directory. It defaults to the version of the running JDK, whatever `setJdkHome` points to, so a consumer that compiles or runs for another release sets it

# Phase 1: Collect

If there's a `mainModuleDescriptor`, extract a `JavaModuleDescriptor` of it. This might cause a `IOException` to be thrown.

All pathElements of `ResolvePathsRequest.ofT` are transformed to Path instances. For every element the name will be resolved in the following order:

1. Module descriptor: verify if the jar or the directory contains `module-info.class`, either at its root or, for a multi-release jar or output directory without one at its root, in the highest `META-INF/versions/N` that does not exceed the target release. If so, its descriptor is transformed to a `JavaModuleDescriptor`, where its ModuleNameSource is marked as `ModuleNameSource.MODULEDESCRIPTOR`

2. Manifest: verify if the jar or directory has a `META-INF/MANIFEST.MF` and if it contains the `Automatic-Module-Name` attribute. If so, an automatic `JavaModuleDescriptor` is created, where its ModuleNameSource is marked as `ModuleNameSource.MANIFEST`.

3. Filename: try to extract the module name based on the filename. If the filename could be transformed to a module name (which is not always the case), an automatic `JavaModuleDescriptor` is created, where its ModuleNameSource is marked as `ModuleNameSource.FILENAME`. When `setTargetRelease` is set, this includes a multi-release jar whose only descriptors are for releases newer than the target release, as `javac` sees it.

When there's an `IOException` with one of the pathElements, the exception is stored in the `ResolvePathsResult.pathExceptions` so the consumer can handle them separately.

The result are a couple of Maps:

* path element to `ModuleNameSource`

* module name to `JavaModuleDescriptor`

# Phase 2: Resolve

If there's a `mainModuleDescriptor`, collect all its direct and indirect requirements.
This contains recursive code and ensures that required modules are only evaluated once.
All these pathElements must be placed on the modulepath, all other pathElements will be marked for the classPath.

# Result

All results will be stored in a `ResolvePathsResult`.

- `getClasspathElements()`, ordered collection of all pathElements that don't belong to the modulepath

- `getMainModuleDescriptor()`, an `JavaModuleDescriptor` instance based on the provided mainModuleDescriptor file

- `getModulepathElements()`, ordered map of the pathElements with their source

- `getPathElements()`, ordered map of the pathElements with their module descriptor

- `getPathExceptions()`, map of pathElements containing only the elements that faced an exception.

