package com.histmersion
package domain.library.verified.search

import stainless.annotation.ghost
import stainless.collection.{Cons, List, Nil}
import stainless.lang.StaticChecks.*

final case class Tokens(items: List[Token]):
  private[search] def sameAs(other: Tokens): Boolean = Tokens.sameItems(items = items, others = other.items)

object Tokens:
  def none: Tokens = {
    Tokens(Nil[Token]())
  }.ensuring(result => result.items.isEmpty && isNormal(result))

  def adding(tokens: Tokens, token: Token): Tokens = {
    Tokens(Cons(token, tokens.items))
  }.ensuring(result => result.items.contains(token) && result.items.size == tokens.items.size + 1)

  def holds(tokens: Tokens, token: Token): Boolean = {
    tokens.items.contains(token)
  }.ensuring(result => result == tokens.items.contains(token))

  def normalised(tokens: Tokens): Tokens = {
    assert(!ascending(tokens.items) || kept(tokens.items))
    Tokens(distinctAscending(tokens.items))
  }.ensuring(result =>
    isNormal(result) && (!isNormal(tokens) || result.sameAs(tokens)) && result.items.isEmpty == tokens.items.isEmpty
  )

  private[search] def isNormal(tokens: Tokens): Boolean = ascending(tokens.items)

  private[search] def admitsAll(tokens: Tokens, hits: List[Token]): Boolean = allIn(items = tokens.items, hits = hits)

  private[search] def admitsAny(tokens: Tokens, hits: List[Token]): Boolean =
    tokens.items.isEmpty || anyIn(items = tokens.items, hits = hits)

  @ghost private[search] def allKept(tokens: Tokens, hits: List[Token]): Boolean = {
    allDistinct(items = tokens.items, hits = hits)
  }.ensuring(result => result && admitsAll(normalised(tokens), hits) == admitsAll(tokens, hits))

  @ghost private[search] def anyKept(tokens: Tokens, hits: List[Token]): Boolean = {
    anyDistinct(items = tokens.items, hits = hits)
  }.ensuring(result => result && admitsAny(normalised(tokens), hits) == admitsAny(tokens, hits))

  private def ascending(items: List[Token]): Boolean = items match
    case Cons(first, rest @ Cons(second, _)) => first.id < second.id && ascending(rest)
    case _                                   => true

  private def sameItems(items: List[Token], others: List[Token]): Boolean = (items, others) match
    case (Cons(item, rest), Cons(other, otherRest)) =>
      item.id == other.id && sameItems(items = rest, others = otherRest)
    case _ => items.isEmpty && others.isEmpty

  private def allIn(items: List[Token], hits: List[Token]): Boolean = items match
    case Cons(head, tail) => hits.contains(head) && allIn(items = tail, hits = hits)
    case _                => true

  private def anyIn(items: List[Token], hits: List[Token]): Boolean = items match
    case Cons(head, tail) => hits.contains(head) || anyIn(items = tail, hits = hits)
    case _                => false

  private def insert(token: Token, items: List[Token]): List[Token] = {
    require(ascending(items))
    items match
      case Cons(head, tail) =>
        if token.id < head.id then Cons(token, items)
        else if token.id == head.id then items
        else Cons(head, insert(token, tail))
      case _ => Cons(token, Nil[Token]())
  }.ensuring(result =>
    ascending(result) && result.nonEmpty &&
      (result.head.id == token.id || (items.nonEmpty && result.head.id == items.head.id))
  )

  private def distinctAscending(items: List[Token]): List[Token] = {
    items match
      case Cons(head, tail) => insert(head, distinctAscending(tail))
      case _                => Nil[Token]()
  }.ensuring(result => ascending(result) && result.isEmpty == items.isEmpty)

  @ghost private def kept(items: List[Token]): Boolean = {
    require(ascending(items))
    items match
      case Cons(_, tail) => kept(tail)
      case _             => true
  }.ensuring(result => result && sameItems(items = distinctAscending(items), others = items))

  @ghost private def allInserted(token: Token, items: List[Token], hits: List[Token]): Boolean = {
    require(ascending(items))
    items match
      case Cons(head, tail) if head.id < token.id => allInserted(token, items = tail, hits = hits)
      case _                                      => true
  }.ensuring(result =>
    val inserted = allIn(items = insert(token, items), hits = hits)
    result && inserted == (hits.contains(token) && allIn(items = items, hits = hits))
  )

  @ghost private def anyInserted(token: Token, items: List[Token], hits: List[Token]): Boolean = {
    require(ascending(items))
    items match
      case Cons(head, tail) if head.id < token.id => anyInserted(token, items = tail, hits = hits)
      case _                                      => true
  }.ensuring(result =>
    val inserted = anyIn(items = insert(token, items), hits = hits)
    result && inserted == (hits.contains(token) || anyIn(items = items, hits = hits))
  )

  @ghost private def allDistinct(items: List[Token], hits: List[Token]): Boolean = {
    items match
      case Cons(head, tail) =>
        allDistinct(items = tail, hits = hits) && allInserted(head, items = distinctAscending(tail), hits = hits)
      case _ => true
  }.ensuring(result =>
    result && allIn(items = distinctAscending(items), hits = hits) == allIn(items = items, hits = hits)
  )

  @ghost private def anyDistinct(items: List[Token], hits: List[Token]): Boolean = {
    items match
      case Cons(head, tail) =>
        anyDistinct(items = tail, hits = hits) && anyInserted(head, items = distinctAscending(tail), hits = hits)
      case _ => true
  }.ensuring(result =>
    result && anyIn(items = distinctAscending(items), hits = hits) == anyIn(items = items, hits = hits)
  )
