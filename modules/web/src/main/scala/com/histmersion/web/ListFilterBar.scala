package com.histmersion
package web

import com.histmersion.api.{Paging, UiLabels, Wording}
import com.raquo.laminar.api.L.*
import com.histmersion.api.library.Facet
import com.histmersion.lint.{tolerated, LintRule}

object ListFilterBar:

  private[web] var typingMs: Int = 0

  def chipItems(counts: List[(String, Int)], selected: List[String]): List[(String, Int)] =
    counts ++ selected.filterNot(v => counts.exists(_._1 == v)).map(_ -> 0)

  def toggled(selected: List[String], v: String): List[String] =
    if selected.contains(v) then selected.filterNot(_ == v) else selected :+ v

  def typed(s: String): Option[String] = Option(s).map(_.trim).filter(_.nonEmpty)

  def date(s: String): Option[String] = typed(s).filter(_.matches("""\d{4}-\d{2}-\d{2}"""))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def optionLabel(v: String, n: Int, show: String => String = v => UiLabels.label(UiLabels.Key(v)).value): String =
    if n > 0 then s"${show(v)} (${Paging.grouped(Paging.GroupSize(n.toLong))})" else show(v)

  def anySet(fields: List[Field[?]]): Boolean = fields.exists(f => f.encoded != f.codec.encode(f.default))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def reset[A](f: Field[A]): UiState.Assign = f := f.default

  def clear(fields: List[Field[?]]): Unit = UiState.set(fields.map(f => reset(f))*)()

  def tooltip(v: String, show: String => String, hint: String => Option[String]): Option[String] =
    val id = Option.when(show(v) != v)(s"($v)")
    (hint(v).toList ++ id.toList) match
      case Nil   => None
      case parts => Some(parts.mkString(" "))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def chips(
      label: String,
      counts: Signal[List[(Facet.Value, Facet.Count)]],
      field: Field[List[String]],
      show: String => String = v => UiLabels.label(UiLabels.Key(v)).value,
      hint: String => Option[String] = _ => None,
      about: String = ""
  ): HtmlElement =
    val items =
      counts
        .map(_.map((v, n) => (v.value: String, n.value)))
        .combineWith(field.signal)
        .map((c, sel) => chipItems(c, sel).map((v, n) => (v, n, sel.contains(v))))
    div(
      cls := "btn-group list-facet",
      role := "group",
      aria.label := label,
      dataAttr("facet") := label,
      cls("is-hidden") <-- items.map(_.isEmpty),
      span(cls := "list-facet-label muted", Option.when(about.nonEmpty)(title := about), Wording.capitalize(label)),
      children <-- items.split(_._1) { (v, _, item) =>
        button(
          typ := "button",
          cls := "btn btn--toggle btn--sm",
          dataAttr("value") := v,
          tooltip(v, show, hint).map(h => title := h),
          aria.pressed <-- item.map(_._3.toString),
          span(show(v)),
          span(cls := "btn-count", child.text <-- item.map(t => Paging.grouped(Paging.GroupSize(t._2.toLong)).value)),
          onClick --> (_ => UiState.set(field := toggled(field.now(), v))())
        )
      }
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def picker(
      label: String,
      counts: Signal[List[(Facet.Value, Facet.Count)]],
      field: Field[Option[String]],
      show: String => String = v => UiLabels.label(UiLabels.Key(v)).value,
      hint: String => Option[String] = _ => None,
      about: String = ""
  ): HtmlElement =
    select(
      cls := "field list-select",
      aria.label := label,
      dataAttr("facet") := label,
      Option.when(about.nonEmpty)(title := about),
      children <-- counts.map(_.map((v, n) => (v.value: String, n.value))).combineWith(field.signal).map { (c, sel) =>
        option(value := "", selected := sel.isEmpty, s"Any $label") ::
          chipItems(c, sel.toList).map((v, n) =>
            option(
              value := v,
              selected := sel.contains(v),
              tooltip(v, show, hint).map(h => title := h),
              optionLabel(v, n, show)
            )
          )
      },
      onChange.mapToValue --> (v => UiState.set(field := typed(v))())
    )

  def text(label: String, field: Field[Option[String]]): HtmlElement =
    val draft = Var(field.now().getOrElse(""))
    def commit(s: String): Unit = if typed(s) != field.now() then UiState.set(field := typed(s))()
    input(
      typ := "search",
      cls := "field list-text",
      placeholder := label,
      aria.label := label,
      controlled(value <-- draft.signal, onInput.mapToValue --> draft.writer),
      field.signal.changes --> (v => if typed(draft.now()) != v then draft.set(v.getOrElse(""))),
      draft.signal.changes.debounce(math.max(0, typingMs)) --> (s => commit(s)),
      onKeyDown.filter(_.key == "Enter") --> (_ => commit(draft.now()))
    )

  def day(label: String, field: Field[Option[String]]): HtmlElement =
    input(
      typ := "date",
      cls := "field list-date",
      aria.label := label,
      title := label,
      value <-- field.signal.map(_.getOrElse("")),
      onChange.mapToValue --> (v => UiState.set(field := date(v))())
    )

  def clearButton(fields: List[Field[?]]): HtmlElement =
    button(
      typ := "button",
      cls := "btn btn--ghost btn--sm list-clear",
      cls("is-hidden") <-- UiState.signal.map(_ => !anySet(fields)),
      "clear filters",
      onClick --> (_ => clear(fields))
    )
