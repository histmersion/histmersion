package com.histmersion
package domain.personal

import com.histmersion.util.data.{DataContribution, DataOwner, OwnedTable}
import com.histmersion.util.data.diagnostics.DataFigures
import com.augustnagro.magnum.DbCon

object PersonalData extends DataContribution:
  val owner: DataOwner = DataOwner("personal")

  val tables: List[OwnedTable] = OwnedTable.all("bookmarks", "notes", "read_marks", "ui_seen")

  def figures(using DbCon): DataFigures = DataFigures.empty
