package com.histmersion.domain.library.sources

object View:
  enum Section derives CanEqual:
    case Summary, Findings, Notes, Toc, Body, All

  enum Scope derives CanEqual:
    case Record, FullText

  final case class Asked(section: Option[Section], scope: Scope, read: Body.Asked)

  enum Tail derives CanEqual:
    case Bare, Scan, Sliced

  enum Part derives CanEqual:
    case Whole(tail: Tail)
    case Summary, Findings, Notes, Toc, Text

  def planned(asked: Asked): Part = asked.section match
    case None                   => Part.Whole(tail(asked.scope, asked.read))
    case Some(Section.All)      => Part.Whole(tail(widened(asked), asked.read))
    case Some(Section.Summary)  => Part.Summary
    case Some(Section.Findings) => Part.Findings
    case Some(Section.Notes)    => Part.Notes
    case Some(Section.Toc)      => Part.Toc
    case Some(Section.Body)     => Part.Text

  private def widened(asked: Asked): Scope =
    if asked.read.from.isDefined || asked.read.heading.isDefined then Scope.FullText else asked.scope

  private def tail(scope: Scope, read: Body.Asked): Tail = scope match
    case Scope.Record                                                 => Tail.Bare
    case Scope.FullText if read.from.isDefined || read.size.isDefined => Tail.Sliced
    case Scope.FullText                                               => Tail.Scan
