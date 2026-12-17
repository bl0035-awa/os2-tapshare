# libs

`build.ps1` expects the Xposed API 82 jar at:

```text
libs/xposed-api-82.jar
```

The jar is not redistributed in this repository. Supply your own copy of the
Xposed API 82 SDK (the `de.robv.android.xposed` classes used by LSPosed/Xposed
modules). Once placed here, the Windows build script will compile the module.
