package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.problem.Problems
import util.data.registry.Contribution
import util.identity.{Origin, Record, Tombstone}

import hearth.kindlings.optics.syntax.*

import java.time.Clock

import scala.caps.SharedCapability

trait Carried extends SharedCapability:
  def owner: Contribution.Owner
  def entries: Vector[Entry]
  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata]
  def recheck(scope: Bundle.Scope, expected: Carried.Metadata): Either[Problems, Carried.Metadata] =
    metadata(scope).map(current => if current == expected then expected else current)
  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page]
  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References]
  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]]

object Carried:
  trait Planned extends Carried, PlanRules

  final case class Mark(uid: Id[Record], origin: Id[Origin], updated: Bundle.Time, creator: Creator)

  final case class Site(clock: Clock, ids: IdSource, origin: Id[Origin]):
    def fresh(creator: Creator): Mark = Mark(ids.next[Record](), origin, Bundle.Time.now(clock), creator)

    def touched(mark: Mark): Mark =
      mark.modify(_.updated).setTo(Bundle.Time.now(clock))

    def buried(mark: Mark, kind: Kind): Tombstone =
      Tombstone(mark.uid, kind.record, mark.origin, Record.Time.lift.carried(Bundle.Time.now(clock)))

  final case class Metadata(asOf: Option[Bundle.Time], reference: Option[Bundle.Reference]) derives CanEqual
