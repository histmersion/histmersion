package com.histmersion
package web

import com.histmersion.api.Paging
import com.raquo.laminar.api.L.*
import com.histmersion.api.Plural
import com.histmersion.lint.{tolerated, LintRule}

object ListPaging:
  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  final case class Listing[A](rows: List[A], page: Paging.Page, extended: Boolean = false) derives CanEqual:
    def hasOlder: Boolean = page.hasMore

  object Listing:
    def empty[A]: Listing[A] = Listing(Nil, Paging.Page.empty)

  def first[A](rows: List[A], page: Paging.Page): Listing[A] = Listing(rows, page)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def appended[A](cur: Listing[A], rows: List[A], page: Paging.Page, id: A => String): Listing[A] =
    val shown = cur.rows.iterator.map(id).toSet
    Listing(cur.rows ++ rows.filterNot(r => shown(id(r))), page, extended = true)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def polled[A](cur: Listing[A], rows: List[A], page: Paging.Page): Listing[A] =
    Listing(rows, page, cur.extended)

  def keepOlder[A](cur: List[A], fresh: List[A], olderThan: (A, A) => Boolean): List[A] =
    fresh.lastOption.fold(fresh)(last => fresh ++ cur.filter(olderThan(_, last)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def pollUpTo[A](cur: Listing[A], id: A => String): Option[String] =
    if cur.extended then cur.rows.lastOption.map(id) else None

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def heading[A](
      l: Listing[A],
      singular: Plural.Noun.Singular,
      state: Option[String],
      stateOf: A => String,
      filters: List[String] = Nil
  ): String =
    Paging.heading(Paging.ShownCount(l.rows.size), Paging.Page.Total(count(l, state, stateOf)), singular).value +
      (if filters.isEmpty then "" else filters.mkString(" · ", ", ", ""))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def count[A](l: Listing[A], state: Option[String], stateOf: A => String): Int =
    if l.page.counts.nonEmpty then state.fold(l.page.all.value)(s => l.page.count(Paging.Page.CountState(s)).value)
    else state.fold(l.rows.size)(s => l.rows.count(stateOf(_) == s))

  def olderButton(hasOlder: Signal[Boolean], busy: Signal[Boolean], load: () => Unit): HtmlElement =
    div(
      cls := "list-more",
      cls("is-hidden") <-- hasOlder.map(!_),
      button(
        typ := "button",
        cls := "btn btn--sm",
        disabled <-- busy,
        child.text <-- busy.map(b => if b then "Loading older…" else "Show older"),
        onClick --> (_ => load())
      )
    )
