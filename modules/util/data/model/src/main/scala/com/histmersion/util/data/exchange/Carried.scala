package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import util.data.registry.Contribution

import scala.caps.SharedCapability

trait Carried extends SharedCapability:
  def owner: Contribution.Owner
  def entries: Vector[Entry]
  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata]
  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page]
  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References]
  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]]

object Carried:
  final case class Metadata(asOf: Option[Bundle.Time], reference: Option[Bundle.Reference]) derives CanEqual
