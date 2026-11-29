package com.histmersion
package domain.library.sources.referrers

import com.augustnagro.magnum.DbCon
import com.histmersion.domain.{CreatedAt, Creator}

trait SourceReferrer:

  def renamed(rename: SourceRename)(using DbCon)(using Creator.New, CreatedAt): RenamedReferences = RenamedReferences()

  def report(source: SourceKeys)(using DbCon): DeleteReport = DeleteReport()

  def deleting(source: SourceKeys, report: DeleteReport)(using DbCon): Unit = ()

  def recorded(source: SourceKeys, line: SourceReferrers.Line, day: SourceReferrers.Day)(using
      DbCon,
      CreatedAt
  ): Option[SourceReferrers.Entry] = None
