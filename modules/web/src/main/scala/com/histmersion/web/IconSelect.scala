package com.histmersion
package web
import com.histmersion.util.problem.{Legacy, Problem}
import com.histmersion.util.problem.Text.sentence

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.Html
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
object IconSelect:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  final case class Opt(
      value: Opt.Value,
      label: Opt.Label,
      icon: Html,
      group: Option[Opt.Group] = None,
      hint: Option[Opt.Hint] = None
  )

  object Opt:
    type Value = Value.T
    object Value extends Newtype[String, Pure]
    type Label = Label.T
    object Label extends Newtype[String, Pure]:
      given Display[T] = Display(_.value)
    type Group = Group.T
    object Group extends Newtype[String, Pure]:
      given Display[T] = Display(_.value)
    type Hint = Hint.T
    object Hint extends Newtype[String, Pure]:
      given Display[T] = Display(_.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def typeAhead(opts: List[Opt], from: Int, prefix: String): Option[Int] =
    val p = prefix.toLowerCase(java.util.Locale.ROOT)
    if p.isEmpty || opts.isEmpty then None
    else
      val n = opts.size
      (1 to n)
        .map(i => (from + i) % n)
        .find(i => opts(i).label.value.toLowerCase(java.util.Locale.ROOT).startsWith(p))
        .orElse(
          Option.when(opts.lift(from).exists(_.label.value.toLowerCase(java.util.Locale.ROOT).startsWith(p)))(from)
        )

  def step(key: String, at: Int, n: Int): Option[Int] =
    if n == 0 then None
    else
      key match
        case "ArrowDown" => Some((at + 1).min(n - 1))
        case "ArrowUp"   => Some((at - 1).max(0))
        case "Home"      => Some(0)
        case "End"       => Some(n - 1)
        case _           => None

  private var seq = 0

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def apply(
      name: Name,
      field: Field[Option[String]],
      options: Signal[List[Opt]],
      disabled: Signal[Boolean] = Val(false),
      why: Problem = Problem.Unclassified(Legacy.Text(""))
  ): HtmlElement =
    seq += 1
    val id = s"isel-$seq"
    val isOpen = Var(false)
    val active = Var(0)
    val opts = Var[List[Opt]](Nil)
    var typed = ""
    var typedAt = 0.0
    var buttonEl: dom.html.Element = null
    var listEl: dom.html.Element = null
    var outside: Option[scala.scalajs.js.Function1[dom.Event, Unit]] = None

    def chosenIndex(): Int = opts.now().indexWhere(_.value.value == field.now().getOrElse("")).max(0)

    def place(): Unit =
      if buttonEl != null && listEl != null then
        val r = buttonEl.getBoundingClientRect()
        listEl.style.setProperty("--pop-minw", s"${r.width}px")
        val w = listEl.getBoundingClientRect().width
        val h = listEl.scrollHeight.toDouble + (listEl.offsetHeight - listEl.clientHeight)
        val fit =
          Preview.underFit(
            Preview.ScreenPixels(r.left),
            Preview.ScreenPixels(r.top),
            Preview.ScreenPixels(r.bottom),
            Preview.ElementSize(r.width),
            Preview.ElementSize(w),
            Preview.ElementSize(h),
            Preview.ViewportWidth(dom.window.innerWidth),
            Preview.ViewportHeight(dom.window.innerHeight)
          )
        listEl.style.setProperty("--pop-x", s"${fit.x}px")
        listEl.style.setProperty("--pop-y", s"${fit.y}px")
        listEl.style.setProperty("--pop-maxh", s"${fit.maxH}px")

    def scrollToActive(): Unit =
      if listEl != null then
        Option(listEl.querySelector(s"#$id-${active.now()}")).foreach(
          _.asInstanceOf[scala.scalajs.js.Dynamic].scrollIntoView(scala.scalajs.js.Dynamic.literal(block = "nearest"))
        )

    def openList(): Unit =
      active.set(chosenIndex())
      isOpen.set(true)
      place()
      listEl.focus()
      scrollToActive()
      val f: scala.scalajs.js.Function1[dom.Event, Unit] = (e: dom.Event) =>
        e.target match
          case n: dom.Node if listEl.contains(n) || buttonEl.contains(n) => ()
          case _                                                         => close(refocus = false)
      outside = Some(f)
      dom.document.addEventListener("pointerdown", f, useCapture = true)

    def close(refocus: Boolean): Unit =
      if isOpen.now() then
        isOpen.set(false)
        outside.foreach(f => dom.document.removeEventListener("pointerdown", f, useCapture = true))
        outside = None
        if refocus && buttonEl != null then buttonEl.focus()

    def choose(i: Int): Unit =
      opts.now().lift(i).foreach(o => UiState.set(field := Option(o.value.value).filter(_.nonEmpty))())
      close(refocus = true)

    def onListKey(e: dom.KeyboardEvent): Unit =
      val n = opts.now().size
      step(e.key, active.now(), n) match
        case Some(i) =>
          e.preventDefault()
          active.set(i)
          scrollToActive()
        case None =>
          e.key match
            case "Enter" | " " => e.preventDefault(); choose(active.now())
            case "Escape"      => e.preventDefault(); e.stopPropagation(); close(refocus = true)
            case "Tab"         => close(refocus = false)
            case k if k.length == 1 && !e.ctrlKey && !e.metaKey && !e.altKey =>
              val now = scala.scalajs.js.Date.now()
              typed = if now - typedAt > 700 then k else typed + k
              typedAt = now
              typeAhead(opts.now(), if typed.length == 1 then active.now() else (active.now() - 1 + n) % n, typed)
                .foreach { i => active.set(i); scrollToActive() }
            case _ => ()

    val current =
      opts.signal
        .combineWith(field.signal)
        .map((os, v) => os.find(_.value.value == v.getOrElse("")).orElse(os.headOption))

    div(
      cls := "icon-select",
      options --> opts.writer,
      button(
        typ := "button",
        cls := "btn icon-select-button",
        aria.label := name.value,
        title <-- disabled.map(d =>
          if d && why.sentence.nonEmpty then s"${name.value} — ${why.sentence}" else name.value
        ),
        htmlAttr("disabled", com.raquo.laminar.codecs.BooleanAsAttrPresenceCodec) <-- disabled,
        htmlAttr("aria-haspopup", com.raquo.laminar.codecs.StringAsIsCodec) := "listbox",
        aria.expanded <-- isOpen.signal,
        aria.controls := s"$id-list",
        onMountCallback(ctx => buttonEl = ctx.thisNode.ref),
        child <-- current.map(
          _.fold(emptyNode: Node)(o =>
            span(cls := "icon-select-icon", onMountCallback(c => HtmlSink.replace(c.thisNode.ref, o.icon)))
          )
        ),
        span(
          cls := "icon-select-label",
          child.text <-- current.map(o => s"${name.value}: ${o.fold("")(_.label.value)}")
        ),
        span(cls := "icon-select-caret", aria.hidden := true, "▾"),
        onClick --> { _ => if isOpen.now() then close(refocus = true) else openList() },
        onKeyDown --> { e =>
          if e.key == "ArrowDown" || e.key == "ArrowUp" then
            e.preventDefault()
            openList()
        }
      ),
      ul(
        idAttr := s"$id-list",
        cls := "icon-select-list",
        cls("is-hidden") <-- isOpen.signal.map(!_),
        role := "listbox",
        tabIndex := -1,
        aria.label := name.value,
        aria.activeDescendant <-- active.signal.map(i => s"$id-$i"),
        onMountCallback(ctx => listEl = ctx.thisNode.ref),
        onKeyDown --> (e => onListKey(e)),
        children <-- opts.signal.combineWith(field.signal).map { (os, v) =>
          val chosen = v.getOrElse("")
          os.zipWithIndex.flatMap { (o, i) =>
            val head = o.group
              .filter(g => i == 0 || os(i - 1).group != o.group)
              .map(g => li(cls := "icon-select-group", role := "presentation", g))
              .toList
            head :+ li(
              idAttr := s"$id-$i",
              cls := "icon-select-option",
              cls("is-active") <-- active.signal.map(_ == i),
              role := "option",
              aria.selected := (o.value.value == chosen),
              dataAttr("value") := o.value.value,
              o.hint.map(h => title := h),
              span(cls := "icon-select-icon", onMountCallback(c => HtmlSink.replace(c.thisNode.ref, o.icon))),
              span(o.label),
              onMouseMove --> { _ => if active.now() != i then active.set(i) },
              onClick --> { _ => choose(i) }
            )
          }
        }
      ),
      windowEvents(_.onResize) --> { _ => if isOpen.now() then place() },
      disabled --> { d => if d then close(refocus = false) },
      onUnmountCallback(_ => close(refocus = false))
    )
