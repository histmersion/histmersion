package com.histmersion.domain.library.notes

import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import java.util.regex.Pattern
import scala.jdk.CollectionConverters.*

final case class Linked(edges: Vector[Edge.Input], topics: Vector[Source.Topic])

object Linked:
  type Target = Target.T
  object Target extends Newtype[String, Pure]:
    private def wikilink: Pattern = Pattern.compile("\\[\\[([a-z][a-z0-9]*_[a-z0-9_]+)(?:\\|[^\\]]*)?\\]\\]")

    private def relation: Pattern = Pattern.compile("^(refutes|challenges|updates|supersedes)_(.+)$")

    def in(notes: Source.Notes): Vector[Target] =
      val whole: Target = lift.carried(notes)
      wikilink.matcher(unwrap(whole)).results().iterator().asScala.map(found => carry(found.group(1))).toVector

    def related(topic: Source.Topic): Option[(Edge.Kind, Target)] =
      val named: Target = lift.carried(topic)
      val matched = relation.matcher(unwrap(named))
      Option.when(matched.matches())(matched.group(1)).flatMap {
        case "refutes"    => Some(Edge.Kind.Refutes -> carry(matched.group(2)))
        case "challenges" => Some(Edge.Kind.Challenges -> carry(matched.group(2)))
        case "updates"    => Some(Edge.Kind.Updates -> carry(matched.group(2)))
        case "supersedes" => Some(Edge.Kind.Supersedes -> carry(matched.group(2)))
        case _            => None
      }

    private[notes] def dated(target: Target): Boolean = Pattern.compile("\\d{4}").matcher(unwrap(target)).find()

    def folded(topic: Source.Topic): Target =
      val named: Target = lift.carried(topic)
      carry(unwrap(named).toLowerCase(Locale.ROOT))

  def of(
      citekey: Citekey,
      notes: Option[Source.Notes],
      topics: Vector[Source.Topic],
      supersededBy: Option[Edge.Name]
  ): Linked =
    val targets = notes.toVector.flatMap(Target.in).distinct.filterNot(_ == Target.lift.carried(citekey))
    val (cited, named) = targets.partition(Target.dated)
    val superseded = supersededBy.map(name => Edge.Input(to = name, kind = Edge.Kind.SupersededBy, from = None))
    val relations = topics
      .flatMap(Target.related)
      .map((kind, target) => Edge.Input(to = Edge.Name.lift.carried(target), kind = kind, from = None))
    val links =
      cited.map(target => Edge.Input(to = Edge.Name.lift.carried(target), kind = Edge.Kind.References, from = None))
    val have = topics.map(Target.folded).toSet
    Linked(
      edges = (superseded.toVector ++ relations ++ links).distinct,
      topics = topics ++ named
        .filterNot(target => have.contains(Target.folded(Source.Topic.lift.carried(target))))
        .map(Source.Topic.lift.carried(_))
    )
