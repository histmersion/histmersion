package com.histmersion
package example

import util.data.backup.Backup

object Example:
  val share: Backup.Share = Backup.Share.none
  val guard = Backup.Share.Guarded
  val untouched = "BackupShare"
