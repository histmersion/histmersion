package com.histmersion
package web.widgets

import api.kernel.style.Class
import api.library.sources.Source
import web.kernel.markup.Classes

import com.raquo.laminar.api.L.*

object StatusBadge:
  def apply(status: Source.Status): HtmlElement =
    span(
      Classes.of(Class.StatusBadge, mark(status)),
      title := s"Status: ${label(status)} (${wire(status)})",
      label(status)
    )

  def dot(status: Source.Status): HtmlElement =
    span(Classes.of(Class.StatusMark, mark(status)), aria.hidden := true)

  def mark(status: Source.Status): Class = status match
    case Source.Status.Foundational => Class.StFoundational
    case Source.Status.Current      => Class.StCurrent
    case Source.Status.Contested    => Class.StContested
    case Source.Status.Superseded   => Class.StSuperseded
    case Source.Status.Debunked     => Class.StDebunked
    case Source.Status.Retracted    => Class.StRetracted
    case Source.Status.Unassessed   => Class.StUnassessed

  def label(status: Source.Status): String = status match
    case Source.Status.Foundational => "Foundational"
    case Source.Status.Current      => "Current"
    case Source.Status.Contested    => "Contested"
    case Source.Status.Superseded   => "Superseded"
    case Source.Status.Debunked     => "Debunked"
    case Source.Status.Retracted    => "Retracted"
    case Source.Status.Unassessed   => "Unassessed"

  def wire(status: Source.Status): String = status match
    case Source.Status.Foundational => "foundational"
    case Source.Status.Current      => "current"
    case Source.Status.Contested    => "contested"
    case Source.Status.Superseded   => "superseded"
    case Source.Status.Debunked     => "debunked"
    case Source.Status.Retracted    => "retracted"
    case Source.Status.Unassessed   => "unassessed"

  def read(text: String): Option[Source.Status] = Source.Status.values.find(status => wire(status) == text.trim)
