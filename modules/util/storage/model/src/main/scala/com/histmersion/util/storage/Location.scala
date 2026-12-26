package com.histmersion
package util.storage

enum Location derives CanEqual:
  case IngestOriginals, Spool, Basemap, Backups, Bundles, GazetteerExtracts, AgentHomes, Plugins, RelinkKit, Install,
    Logs, UserConfig, Scratch, DatabaseCluster, CorpusFolder, GazetteerFolder, GazetteerDrop, GazetteerSeed, Converter,
    Toolchain, CodexSessions, DataDirectory, CacheDirectory, Postgres, PostgresTools, Executables, Credentials,
    PluginRoot, Recordings, SystemMemory
