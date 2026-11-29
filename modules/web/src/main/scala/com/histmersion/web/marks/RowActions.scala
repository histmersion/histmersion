package com.histmersion
package web.marks

import com.histmersion.web.NewTabLink
import com.histmersion.web.ui.ContextMenu
import com.raquo.laminar.api.L.*
import com.histmersion.lint.{tolerated, LintRule}

object RowActions:

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def apply(ref: ItemRef, href: ItemRef.Href, byline: String = ""): Modifier[HtmlElement] =
    List(
      cls("has-actions") := true,
      ContextMenu.on(ContextMenu.OnTitle(shown"Actions: ${ref.title}"), () => ItemMenu.entries(ref, byline)),
      div(
        cls := "row-actions",
        ItemActions.bookmarkButton(ref, compact = ItemActions.BookmarkButtonCompact.Compact),
        NewTabLink(NewTabLink.Href(href.value), NewTabLink.Label(ref.title.value))
      )
    )
