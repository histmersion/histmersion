package com.histmersion
package example

import util.data.backup.BackupShare

object Example:
  val share: BackupShare = BackupShare.none
  val guard = BackupShare.Guarded
  val untouched = "BackupShare"
