package com.histmersion
package web.explore

import kernel.Newtype
import web.kernel.map.Camera
import web.kernel.route.Hashed

import io.github.iltotore.iron.constraint.any.Pure

final case class MapPrefs(
    base: Option[BaseMap],
    names: MapPrefs.Shown,
    depthPhysical: Option[MapPrefs.Shown],
    depthReadable: Option[MapPrefs.Shown],
    contours: MapPrefs.Shown,
    language: Option[MapPrefs.Language],
    motion: MapMotion,
    camera: Option[Camera]
) derives CanEqual:
  def seaDepth(style: BaseMap.VectorStyle): MapPrefs.Shown = style match
    case BaseMap.VectorStyle.Physical => depthPhysical.getOrElse(MapPrefs.depthByDefault(style))
    case BaseMap.VectorStyle.Readable => depthReadable.getOrElse(MapPrefs.depthByDefault(style))

  private def changed(
      base: Option[BaseMap] = base,
      names: MapPrefs.Shown = names,
      depthPhysical: Option[MapPrefs.Shown] = depthPhysical,
      depthReadable: Option[MapPrefs.Shown] = depthReadable,
      contours: MapPrefs.Shown = contours,
      language: Option[MapPrefs.Language] = language,
      motion: MapMotion = motion,
      camera: Option[Camera] = camera
  ): MapPrefs =
    MapPrefs(
      base = base,
      names = names,
      depthPhysical = depthPhysical,
      depthReadable = depthReadable,
      contours = contours,
      language = language,
      motion = motion,
      camera = camera
    )

  def showingBase(chosen: BaseMap): MapPrefs = changed(base = Some(chosen))

  def showingNames(shown: MapPrefs.Shown): MapPrefs = changed(names = shown)

  def showingSeaDepth(style: BaseMap.VectorStyle, shown: MapPrefs.Shown): MapPrefs =
    val chosen = Option.when(shown != MapPrefs.depthByDefault(style))(shown)
    style match
      case BaseMap.VectorStyle.Physical => changed(depthPhysical = chosen)
      case BaseMap.VectorStyle.Readable => changed(depthReadable = chosen)

  def showingContours(shown: MapPrefs.Shown): MapPrefs = changed(contours = shown)

  def speaking(chosen: Option[MapPrefs.Language]): MapPrefs = changed(language = chosen)

  def moving(chosen: MapMotion): MapPrefs = changed(motion = chosen)

  def looking(at: Camera): MapPrefs = changed(camera = Some(at))

  def optionsReset: MapPrefs =
    changed(
      names = MapPrefs.none.names,
      depthPhysical = None,
      depthReadable = None,
      contours = MapPrefs.none.contours,
      language = None
    )

  def optionsDefault: Boolean = optionsReset == this

object MapPrefs:
  enum Shown(val wire: String) derives CanEqual:
    case Visible extends Shown("shown")
    case Hidden extends Shown("hidden")

  object Shown:
    def read(wire: String): Option[Shown] = values.find(_.wire == wire.trim)

  type Language = Language.T
  object Language extends Newtype[String, Pure]:
    val local: Language = Language("local")

    def offered: Vector[(Language, String)] = Vector(
      Language("en") -> "English",
      local -> "Local (own script)",
      Language("de") -> "Deutsch",
      Language("fr") -> "Français",
      Language("it") -> "Italiano",
      Language("es") -> "Español",
      Language("el") -> "Ελληνικά",
      Language("tr") -> "Türkçe",
      Language("ru") -> "Русский",
      Language("ar") -> "العربية",
      Language("he") -> "עברית",
      Language("fa") -> "فارسی",
      Language("zh-Hans") -> "中文"
    )

    def read(wire: String): Option[Language] = offered.map(_._1).find(language => unwrap(language) == wire.trim)

    extension (language: Language)
      def wire: String = unwrap(language)
      def nameKey: String = if language == local then "name" else s"name:${unwrap(language)}"

  def depthByDefault(style: BaseMap.VectorStyle): Shown = style match
    case BaseMap.VectorStyle.Physical => Shown.Visible
    case BaseMap.VectorStyle.Readable => Shown.Hidden

  def none: MapPrefs = MapPrefs(
    base = None,
    names = Shown.Visible,
    depthPhysical = None,
    depthReadable = None,
    contours = Shown.Visible,
    language = None,
    motion = MapMotion.System,
    camera = None
  )

  def entries(prefs: MapPrefs): Vector[Hashed.Entry] =
    Vector(
      prefs.base.map(base => Hashed.Entry(key = "base", text = base.wire)),
      Option.when(prefs.names == Shown.Hidden)(Hashed.Entry(key = "names", text = Shown.Hidden.wire)),
      prefs.depthPhysical.map(shown => Hashed.Entry(key = "depthPhysical", text = shown.wire)),
      prefs.depthReadable.map(shown => Hashed.Entry(key = "depthReadable", text = shown.wire)),
      Option.when(prefs.contours == Shown.Hidden)(Hashed.Entry(key = "contours", text = Shown.Hidden.wire)),
      prefs.language.map(language => Hashed.Entry(key = "lang", text = language.wire)),
      Option.when(prefs.motion != MapMotion.System)(Hashed.Entry(key = "motion", text = prefs.motion.wire)),
      prefs.camera.map(camera => Hashed.Entry(key = "at", text = camera.written))
    ).flatten

  def read(entries: Vector[Hashed.Entry]): MapPrefs =
    def first[A](key: String, parse: String -> Option[A]): Option[A] =
      entries.filter(_.key == key).flatMap(entry => parse(entry.text)).headOption
    def defaulted(key: String, style: BaseMap.VectorStyle): Option[Shown] =
      first(key, Shown.read).filter(_ != depthByDefault(style))
    MapPrefs(
      base = first("base", BaseMap.read),
      names = first("names", Shown.read).getOrElse(Shown.Visible),
      depthPhysical = defaulted("depthPhysical", BaseMap.VectorStyle.Physical),
      depthReadable = defaulted("depthReadable", BaseMap.VectorStyle.Readable),
      contours = first("contours", Shown.read).getOrElse(Shown.Visible),
      language = first("lang", Language.read),
      motion = first("motion", MapMotion.read).getOrElse(MapMotion.System),
      camera = first("at", Camera.read)
    )
