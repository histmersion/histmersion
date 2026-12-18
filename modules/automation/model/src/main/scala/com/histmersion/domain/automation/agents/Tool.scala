package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import domain.kernel.capability.Authority
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.publicInBinary
import scala.compiletime.{erasedValue, summonInline}

trait Tool

object Tool:
  final case class Named[T](name: ToolName) derives CanEqual

  type All[Ts <: Tuple] <: Tool = Ts match
    case EmptyTuple   => Tool
    case head *: tail => head & All[tail]

  final class Names[Ts <: Tuple] @publicInBinary private[agents] (val names: Vector[ToolName])

  object Names:
    inline given offered: [Ts <: Tuple] => Names[Ts] = new Names[Ts](listed[Ts])

    private inline def listed[Ts <: Tuple]: Vector[ToolName] = inline erasedValue[Ts] match
      case _: EmptyTuple     => Vector.empty
      case _: (head *: tail) => summonInline[Named[head]].name +: listed[tail]

  final class Grant[+T <: Tool] private[agents] (val step: AgentRun.Step) extends Authority

  trait Contribution:
    type Granting <: Tool
    def name: ToolName
    def description: Contribution.Description
    def inputSchema: Contribution.Schema
    def reads: Set[Contribution.Read]
    def call(arguments: Contribution.Arguments)(using Grant[Granting]): Either[Problems, Contribution.Answer]

  object Contribution:
    abstract class Of[T <: Tool](using named: Named[T]) extends Contribution:
      final type Granting = T
      final def name: ToolName = named.name

    enum Read derives CanEqual:
      case Library, Research, Catalogue, Media

    type Description = Description.T
    object Description extends Newtype[String, Pure]

    type Schema = Schema.T
    object Schema extends Newtype[String, Pure]

    type Arguments = Arguments.T
    object Arguments extends Newtype[String, Pure]

    type Answer = Answer.T
    object Answer extends Newtype[String, Pure]

  trait GetSource extends Tool
  object GetSource:
    given Named[GetSource] = Named(ToolName("get_source"))

  trait Passages extends Tool
  object Passages:
    given Named[Passages] = Named(ToolName("passages"))

  trait Search extends Tool
  object Search:
    given Named[Search] = Named(ToolName("search"))

  trait Facets extends Tool
  object Facets:
    given Named[Facets] = Named(ToolName("facets"))

  trait Neighbors extends Tool
  object Neighbors:
    given Named[Neighbors] = Named(ToolName("neighbors"))

  trait Query extends Tool
  object Query:
    given Named[Query] = Named(ToolName("query"))

  trait GetArticle extends Tool
  object GetArticle:
    given Named[GetArticle] = Named(ToolName("get_article"))

  trait Followups extends Tool
  object Followups:
    given Named[Followups] = Named(ToolName("followups"))

  trait CheckEdits extends Tool
  object CheckEdits:
    given Named[CheckEdits] = Named(ToolName("check_edits"))

  trait ArticleCoverage extends Tool
  object ArticleCoverage:
    given Named[ArticleCoverage] = Named(ToolName("article_coverage"))
