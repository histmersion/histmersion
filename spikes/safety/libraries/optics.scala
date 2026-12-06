package safety.library.opticsprobe

import hearth.kindlings.optics.syntax.*

final case class Row(name: String, year: Long)

object OpticsProbe:
  def rename(row: Row, name: String): Row = row.modify(_.name).setTo(name)
