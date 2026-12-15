package com.histmersion
package util.data.verified.exchange

import stainless.annotation.ghost
import stainless.collection.{Cons, List, Nil}
import stainless.lang.StaticChecks.*

final case class Selection(taken: List[Mapping.Key], mappings: List[Mapping])

object Selection:
  sealed abstract class Verdict
  object Verdict:
    case object Accepted extends Verdict
    case object Refused extends Verdict

  def empty: Selection = {
    Selection(taken = Nil[Mapping.Key](), mappings = Nil[Mapping]())
  }.ensuring(result => result.taken.isEmpty && result.mappings.isEmpty)

  def taking(selection: Selection, key: Mapping.Key): Selection = {
    Selection(taken = Cons(key, selection.taken), mappings = selection.mappings)
  }.ensuring(result => result.taken.contains(key) && result.mappings.size == selection.mappings.size)

  def mapping(selection: Selection, mapping: Mapping): Selection = {
    Selection(taken = selection.taken, mappings = Cons(mapping, selection.mappings))
  }.ensuring(result => result.mappings.contains(mapping) && result.taken.size == selection.taken.size)

  def accepted(verdict: Verdict): Boolean = {
    verdict match
      case Verdict.Accepted => true
      case Verdict.Refused  => false
  }.ensuring(result =>
    result == (verdict match
      case Verdict.Accepted => true
      case Verdict.Refused  => false)
  )

  def renames(selection: Selection): Verdict = {
    if functional(selection.mappings) && injective(selection.mappings) && free(selection.mappings, selection.taken)
    then Verdict.Accepted
    else Verdict.Refused
  }.ensuring(result =>
    accepted(result) ==
      (functional(selection.mappings) && injective(selection.mappings) && free(selection.mappings, selection.taken))
  )

  def folds(selection: Selection): Verdict = {
    if functional(selection.mappings) && terminal(pending = selection.mappings, all = selection.mappings)
    then Verdict.Accepted
    else Verdict.Refused
  }.ensuring(result =>
    accepted(result) ==
      (functional(selection.mappings) && terminal(pending = selection.mappings, all = selection.mappings))
  )

  def folded(selection: Selection, key: Mapping.Key): Mapping.Key = {
    if accepted(folds(selection)) then
      assert(idempotent(selection.mappings, key))
      target(selection.mappings, key)
    else key
  }.ensuring(result =>
    (!accepted(folds(selection)) && result.rank == key.rank) ||
      (accepted(folds(selection)) && result.rank == target(selection.mappings, key).rank &&
        target(selection.mappings, result).rank == result.rank)
  )

  private def domain(mappings: List[Mapping], key: Mapping.Key): Boolean = mappings match
    case Cons(head, rest) => head.from.rank == key.rank || domain(rest, key)
    case _                => false

  private def range(mappings: List[Mapping], key: Mapping.Key): Boolean = mappings match
    case Cons(head, rest) => head.to.rank == key.rank || range(rest, key)
    case _                => false

  private def functional(mappings: List[Mapping]): Boolean = mappings match
    case Cons(head, rest) => !domain(rest, head.from) && functional(rest)
    case _                => true

  private def injective(mappings: List[Mapping]): Boolean = mappings match
    case Cons(head, rest) => !range(rest, head.to) && injective(rest)
    case _                => true

  private def free(mappings: List[Mapping], taken: List[Mapping.Key]): Boolean = mappings match
    case Cons(head, rest) => !occupied(taken, head.to) && free(rest, taken)
    case _                => true

  private def occupied(taken: List[Mapping.Key], key: Mapping.Key): Boolean = taken match
    case Cons(head, rest) => head.rank == key.rank || occupied(rest, key)
    case _                => false

  private def terminal(pending: List[Mapping], all: List[Mapping]): Boolean = pending match
    case Cons(head, rest) => !domain(all, head.to) && terminal(pending = rest, all = all)
    case _                => true

  private def target(mappings: List[Mapping], key: Mapping.Key): Mapping.Key = mappings match
    case Cons(head, rest) => if head.from.rank == key.rank then head.to else target(rest, key)
    case _                => key

  @ghost private def absent(mappings: List[Mapping], key: Mapping.Key): Boolean = {
    require(!domain(mappings, key))
    mappings match
      case Cons(_, rest) => absent(rest, key)
      case _             => true
  }.ensuring(result => result && target(mappings, key).rank == key.rank)

  @ghost private def idempotent(mappings: List[Mapping], key: Mapping.Key): Boolean = {
    require(terminal(pending = mappings, all = mappings))
    targetTerminal(pending = mappings, all = mappings, key = key)
  }.ensuring(result => result && target(mappings, target(mappings, key)).rank == target(mappings, key).rank)

  @ghost private def targetTerminal(pending: List[Mapping], all: List[Mapping], key: Mapping.Key): Boolean = {
    require(terminal(pending = pending, all = all))
    pending match
      case Cons(head, rest) =>
        if head.from.rank == key.rank then absent(mappings = all, key = head.to)
        else targetTerminal(pending = rest, all = all, key = key)
      case _ => true
  }.ensuring(result =>
    result && (target(pending, key).rank == key.rank ||
      target(all, target(pending, key)).rank == target(pending, key).rank)
  )
