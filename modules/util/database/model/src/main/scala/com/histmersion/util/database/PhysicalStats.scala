package com.histmersion
package util.database

import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait PhysicalStats:
  def database: Either[Problems, PhysicalStats.Database]
  def tables: Either[Problems, Vector[PhysicalStats.Table]]

object PhysicalStats:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  final case class Database(name: Name, bytes: Schema.Bytes) derives CanEqual

  final case class Table(name: Schema.Table, bytes: Schema.Bytes) derives CanEqual

  def largestFirst(tables: Vector[Table]): Vector[Table] =
    tables.sorted(using Ordering.by[Table, Schema.Bytes](_.bytes).reverse.orElseBy(_.name))

  final class Fixed(measured: Either[Problems, Database], sized: Either[Problems, Vector[Table]]) extends PhysicalStats:
    def database: Either[Problems, Database] = measured
    def tables: Either[Problems, Vector[Table]] = sized.map(largestFirst)
