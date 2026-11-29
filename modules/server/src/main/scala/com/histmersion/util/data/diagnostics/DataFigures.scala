package com.histmersion
package util.data.diagnostics

final case class DataFigures(counts: List[DataCount] = Nil):
  def count(noun: DataCount.Noun): Option[DataCount.Count] = counts.collectFirst { case DataCount(`noun`, n) => n }

object DataFigures:

  val empty: DataFigures = DataFigures()
