package com.histmersion
package web
import com.histmersion.util.problem.Problem

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import com.histmersion.api.RowCount
import com.histmersion.api.UiLabels
import com.histmersion.api.Plural
import com.histmersion.api.Paging
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class TabState[Row](
    rows: List[Row] = Nil,
    total: RowCount = RowCount(0),
    shown: RowCount = RowCount(0),
    loading: TabState.Loading = TabState.Loading.Idle,
    error: Option[Problem] = None,
    loaded: TabState.Loaded = TabState.Loaded.Pending,
    extras: List[TabState.Extras] = Nil
):

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def left: RowCount = RowCount(math.max(0, math.max(total.value, rows.size) - shown.value))

  def moreLabel(page: ResultsPaging.PageNumber): Option[UiLabels.Text] = ResultsPaging.moreLabel(left, page)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def countLine(singular: Plural.Noun.Singular, plural: Plural.Noun.Plural): UiLabels.Text =
    if !loaded.loaded then UiLabels.Text("loading…")
    else
      ResultsPaging.countLine(
        Paging.Shown(shown.value),
        Paging.Page.Total(math.max(total.value, rows.size)),
        singular,
        plural,
        extras.map(e => UiLabels.Text(e.value))
      )

object TabState:

  enum Loading derives CanEqual:
    case Loading, Idle
  object Loading:
    extension (loading: Loading) def loading: Boolean = loading == Loading
  enum Loaded derives CanEqual:
    case Loaded, Pending
  object Loaded:
    extension (loaded: Loaded) def loaded: Boolean = loaded == Loaded
  export TabPage.Extras

  @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
  def loading[Row](s: TabState[Row]): TabState[Row] = s.copy(loading = Loading.Loading, error = None)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def first[Row](p: TabPage[Row], page: ResultsPaging.PageNumber): TabState[Row] =
    TabState(p.rows, p.total, RowCount(math.min(page.value, p.rows.size)), loaded = Loaded.Loaded, extras = p.extras)

  @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def appended[Row](s: TabState[Row], p: TabPage[Row], page: ResultsPaging.PageNumber): TabState[Row] =
    val rows = s.rows ++ p.rows
    s.copy(
      rows = rows,
      total = p.total,
      shown = RowCount(math.min(s.shown.value + page.value, rows.size)),
      loading = Loading.Idle,
      error = None,
      extras = p.extras
    )

  @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
  def failed[Row](s: TabState[Row], message: Problem): TabState[Row] =
    s.copy(loading = Loading.Idle, error = Some(message), loaded = Loaded.Loaded)

  @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def more[Row](s: TabState[Row], page: ResultsPaging.PageNumber): Either[ResultsPaging.PageNumber, TabState[Row]] =
    if s.shown.value + page.value <= s.rows.size || s.rows.size >= s.total.value then
      Right(s.copy(shown = RowCount(math.min(s.shown.value + page.value, s.rows.size))))
    else Left(ResultsPaging.PageNumber(s.rows.size))
