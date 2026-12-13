package com.histmersion
package plugin.api

import scala.language.experimental.safe

trait LicenceReader:
  def readName(statement: Licence): Licence.Read
  def readUrl(url: Licence): Licence.Read
  def readFirst(statements: Vector[Licence]): Licence.Read
