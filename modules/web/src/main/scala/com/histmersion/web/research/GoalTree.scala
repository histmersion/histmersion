package com.histmersion
package web.research

import api.automation.goals.Goal
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object GoalTree:
  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]:
    def root: Depth = carry(0)
    def below(depth: Depth): Depth = carry(unwrap(depth) + 1)

  final case class Row(goal: Goal, depth: Depth)

  def ordered(goals: Vector[Goal]): Vector[Row] =
    val sorted = goals.sortBy(_.slug).distinctBy(_.slug)
    val slugs = sorted.map(_.slug).toSet
    val children = sorted.groupBy(_.parentSlug.filter(slugs.contains))
    @scala.annotation.tailrec
    def walk(pending: List[Row], seen: Set[Goal.Slug], rows: Vector[Row]): Vector[Row] = pending match
      case row :: rest =>
        if seen.contains(row.goal.slug) then walk(rest, seen, rows)
        else
          val next = children
            .getOrElse(Some(row.goal.slug), Vector.empty)
            .map(goal => Row(goal, Depth.below(row.depth)))
            .toList
          walk(next ::: rest, seen + row.goal.slug, rows :+ row)
      case Nil => rows
    val roots = children.getOrElse(None, Vector.empty).map(goal => Row(goal, Depth.root))
    walk((roots ++ sorted.map(goal => Row(goal, Depth.root))).toList, Set.empty, Vector.empty)
