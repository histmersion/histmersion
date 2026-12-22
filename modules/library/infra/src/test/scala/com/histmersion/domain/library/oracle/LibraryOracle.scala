package com.histmersion
package domain.library.oracle

import scala.io.Source

object LibraryOracle:
  enum Snapshot:
    case Crafted, Resolved

  def resource(name: String): String =
    val source = Source.fromResource(s"oracle/library/$name")
    try source.mkString
    finally source.close()
