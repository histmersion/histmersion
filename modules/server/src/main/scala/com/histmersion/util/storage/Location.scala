package com.histmersion
package util.storage

import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
enum Location derives CanEqual:
  case IngestOriginals

  case Spool

  case Basemap

  case Backups

  case Bundles

  case GazetteerExtracts

  case AgentHomes

  case Plugins

  case RelinkKit

  case Install

  case Logs

  case UserConfig

  case Scratch

  case DatabaseCluster

  case CorpusFolder

  case GazetteerFolder

  case GazetteerDrop

  case GazetteerSeed

  case Converter

  case Toolchain

  case CodexSessions

  case DataDirectory

  case CacheDirectory

  case Postgres

  case PostgresTools

  case Executables
