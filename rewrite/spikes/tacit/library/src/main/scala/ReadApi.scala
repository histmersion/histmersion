package com.histmersion
package spike.tacit.capability

import language.experimental.safe

final class LibraryRead private[capability] (private val requested: Set[String]) extends caps.SharedCapability:
  private def requireRead(name: String): Unit =
    if !requested.contains(name) then throw SecurityException("Read not lent: " + name)

  def getSource(id: String): String =
    requireRead("get_source")
    if id == "fixture-source" then "Synthetic source: 1848" else "Source not found"

  def passages(id: String): List[String] =
    requireRead("passages")
    if id == "fixture-source" then List("Synthetic passage one", "Synthetic passage two") else Nil

object ReadApi:
  def requestLibraryRead[A](requested: Set[String])(work: LibraryRead^ ?=> A): A =
    if !requested.subsetOf(GeneratedPolicy.reads) then throw SecurityException("Read outside role/starter policy")
    work(using new LibraryRead(requested))
