package com.histmersion
package util.data.checks

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Report(
    rule: Rule.Name,
    description: Report.Description,
    count: Report.Count,
    items: Vector[Report.Item]
) derives CanEqual

object Report:
  type Description = Description.T
  object Description extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](found: Vector[A]): Count = carry(found.size)

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    extension (limit: Limit) def listed[A](found: Vector[A]): Vector[A] = found.take(unwrap(limit).max(0))

  type Target = Target.T
  object Target extends Newtype[String, Pure]

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]

  final case class Item(target: Target, detail: Detail) derives CanEqual

  def listed(rule: Rule.Name, description: Description, found: Vector[Item], limit: Limit): Report =
    Report(rule = rule, description = description, count = Count.of(found), items = limit.listed(found))
