package com.histmersion
package util.data.backup

import util.data.diagnostics.Figure
import util.database.Schema
import util.storage.Location

final case class BackupShare(
    stores: Vector[Location],
    guarded: Vector[BackupShare.Guarded],
    rowsLeftOut: Vector[Schema.Table]
) derives CanEqual

object BackupShare:
  final case class Guarded(table: Schema.Table, noun: Figure.Noun) derives CanEqual

  def none: BackupShare = BackupShare(stores = Vector.empty, guarded = Vector.empty, rowsLeftOut = Vector.empty)
