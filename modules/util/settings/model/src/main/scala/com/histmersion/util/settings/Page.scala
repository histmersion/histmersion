package com.histmersion.util.settings

final case class Page(sections: Vector[Page.Section]) derives CanEqual

object Page:
  final case class Section(id: Setting.Section, doc: Option[Setting.Doc], readings: Vector[Setting.Reading])
      derives CanEqual

  def of(catalogue: Catalogue, readings: Vector[Setting.Reading], within: Option[Setting.Key]): Page =
    val shown =
      readings.filter(reading => within.forall(prefix => reading.setting.key.under(prefix) == Setting.Placement.Inside))
    Page(
      shown
        .map(_.setting.section)
        .distinct
        .map(section => Section(section, catalogue.docs.get(section), shown.filter(_.setting.section == section)))
    )
