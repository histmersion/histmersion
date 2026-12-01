package com.histmersion
package domain.media.imports

private[imports] object MediaStep:
  def each[A](failed: scala.collection.mutable.Builder[String, List[String]])(what: => String)(write: => A): Option[A] =
    try Some(write)
    catch
      case e: InterruptedException        => throw e
      case scala.util.control.NonFatal(e) =>
        scribe.warn(s"media import: $what: ${e.getMessage}")
        failed += s"$what: ${e.getClass.getSimpleName}: ${e.getMessage}"
        None
