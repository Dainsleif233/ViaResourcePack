# ViaResourcePack

[中文](README.md)

A Fabric client mod/tool that lets Minecraft load resource packs made for earlier versions.

## Known limitations

Only content with a clear equivalent can be migrated automatically. Unmapped cells in old texture atlases, removed resources, and some custom models, shaders, and other mod formats may need manual adjustments.  
The log reports issues that were found but not handled, and points to the location of `warnings.txt` in the cache entry; this report can still be viewed when the cached pack is reused.

## CLI

Run as a CLI tool. See [docs/CLI.md](docs/CLI.md).

## API

Provides a callable API. See [docs/API.md](docs/API.md).
