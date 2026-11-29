package com.histmersion
package web.ui

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.web.BoundedCache
import com.histmersion.api.library.Filter

object Layout:
  type HandleWidth = HandleWidth.T
  object HandleWidth extends Newtype[Double, Pure]
  type MarkerRadiusDefault = MarkerRadiusDefault.T
  object MarkerRadiusDefault extends Newtype[Int, Pure]
  type MaxBuckets = MaxBuckets.T
  object MaxBuckets extends Newtype[Long, Pure]
  type ResizeSettleMs = ResizeSettleMs.T
  object ResizeSettleMs extends Newtype[Int, Pure]
  type MinSpan = MinSpan.T
  object MinSpan extends Newtype[Long, Pure]
  type WindowMaxWidth = WindowMaxWidth.T
  object WindowMaxWidth extends Newtype[Double, Pure]
  type WindowMaxHeight = WindowMaxHeight.T
  object WindowMaxHeight extends Newtype[Double, Pure]
  type MergeWindowMaxWidth = MergeWindowMaxWidth.T
  object MergeWindowMaxWidth extends Newtype[Double, Pure]
  type MergeWindowMaxHeight = MergeWindowMaxHeight.T
  object MergeWindowMaxHeight extends Newtype[Double, Pure]
  type WindowCascadeOffset = WindowCascadeOffset.T
  object WindowCascadeOffset extends Newtype[Int, Pure]
  type WindowCascadeSlots = WindowCascadeSlots.T
  object WindowCascadeSlots extends Newtype[Int, Pure]
  type PickerMax = PickerMax.T
  object PickerMax extends Newtype[Int, Pure]
  type SpiderMax = SpiderMax.T
  object SpiderMax extends Newtype[Int, Pure]
  type FitMaxZoom = FitMaxZoom.T
  object FitMaxZoom extends Newtype[Int, Pure]
  type AreaLabelMinZoom = AreaLabelMinZoom.T
  object AreaLabelMinZoom extends Newtype[Int, Pure]
  type OverlayFetchLimit = OverlayFetchLimit.T
  object OverlayFetchLimit extends Newtype[Int, Pure]
  type OverlayRangeFetchLimit = OverlayRangeFetchLimit.T
  object OverlayRangeFetchLimit extends Newtype[Int, Pure]
  type ClusterAnimateMax = ClusterAnimateMax.T
  object ClusterAnimateMax extends Newtype[Int, Pure]
  type PlaybackWindowHalf = PlaybackWindowHalf.T
  object PlaybackWindowHalf extends Newtype[Long, Pure]
  type PlaybackDuration = PlaybackDuration.T
  object PlaybackDuration extends Newtype[Double, Pure]
  type PlaybackFetchSeconds = PlaybackFetchSeconds.T
  object PlaybackFetchSeconds extends Newtype[Double, Pure]
  type PlaybackFetchLimit = PlaybackFetchLimit.T
  object PlaybackFetchLimit extends Newtype[Int, Pure]
  type PlaybackLeadSeconds = PlaybackLeadSeconds.T
  object PlaybackLeadSeconds extends Newtype[Double, Pure]
  type PlaybackAreaFadeSeconds = PlaybackAreaFadeSeconds.T
  object PlaybackAreaFadeSeconds extends Newtype[Double, Pure]
  type ExitAnimMs = ExitAnimMs.T
  object ExitAnimMs extends Newtype[Int, Pure]
  type LayerReloadMs = LayerReloadMs.T
  object LayerReloadMs extends Newtype[Int, Pure]
  type RangeReloadMs = RangeReloadMs.T
  object RangeReloadMs extends Newtype[Int, Pure]
  type GeoCacheSize = GeoCacheSize.T
  object GeoCacheSize extends Newtype[Int, Pure]
  type GeoCacheChars = GeoCacheChars.T
  object GeoCacheChars extends Newtype[Long, Pure]
  type CardCacheSize = CardCacheSize.T
  object CardCacheSize extends Newtype[Int, Pure]:
    extension (size: CardCacheSize) def maxEntries: BoundedCache.MaxEntries = BoundedCache.MaxEntries(size.value)
  type IdentCacheSize = IdentCacheSize.T
  object IdentCacheSize extends Newtype[Int, Pure]
  type PlaceLabelCacheSize = PlaceLabelCacheSize.T
  object PlaceLabelCacheSize extends Newtype[Int, Pure]
  type TabReloadMs = TabReloadMs.T
  object TabReloadMs extends Newtype[Int, Pure]
  type TabFetch = TabFetch.T
  object TabFetch extends Newtype[Int, Pure]:
    extension (fetch: TabFetch) def asLimit: Filter.Limit = Filter.Limit(fetch.value)
  type TabPage = TabPage.T
  object TabPage extends Newtype[Int, Pure]
  type LibraryPage = LibraryPage.T
  object LibraryPage extends Newtype[Int, Pure]
  type ReadingFindings = ReadingFindings.T
  object ReadingFindings extends Newtype[Int, Pure]
  type ReadingOpening = ReadingOpening.T
  object ReadingOpening extends Newtype[Int, Pure]
  type HoverDelayMs = HoverDelayMs.T
  object HoverDelayMs extends Newtype[Int, Pure]
  type CountersRefreshMs = CountersRefreshMs.T
  object CountersRefreshMs extends Newtype[Int, Pure]

  val sidebarMinWidth: Px = Px(320)
  val sidebarMaxWidth: Px = Px(800)
  val sidebarDefault: Px = Px(480)
  val overviewHeight: Px = Px(44)
  val overviewBase: Px = Px(30)
  val detailHeight: Px = Px(58)
  val detailBase: Px = Px(40)
  val handleWidth: HandleWidth = HandleWidth(6.0)
  val markerRadiusDefault: MarkerRadiusDefault = MarkerRadiusDefault(5)
  val maxBuckets: MaxBuckets = MaxBuckets(1500L)

  val resizeSettleMs: ResizeSettleMs = ResizeSettleMs(120)
  val minSpan: MinSpan = MinSpan(10L)
  val windowMinWidth: Px = Px(300)
  val windowMinHeight: Px = Px(200)
  val windowMaxWidth: WindowMaxWidth = WindowMaxWidth(780.0)
  val windowMaxHeight: WindowMaxHeight = WindowMaxHeight(600.0)

  val mergeWindowMaxWidth: MergeWindowMaxWidth = MergeWindowMaxWidth(1500.0)
  val mergeWindowMaxHeight: MergeWindowMaxHeight = MergeWindowMaxHeight(1000.0)
  val windowCascadeOffset: WindowCascadeOffset = WindowCascadeOffset(28)

  val mapOptionsMinBelow: Px = Px(280)
  val windowCascadeSlots: WindowCascadeSlots = WindowCascadeSlots(5)
  val pickerMax: PickerMax = PickerMax(15)

  val spiderMax: SpiderMax = SpiderMax(40)
  val fitMaxZoom: FitMaxZoom = FitMaxZoom(9)

  val areaLabelMinZoom: AreaLabelMinZoom = AreaLabelMinZoom(5)

  val mediaMarkerWidth: Px = Px(32)
  val mediaMarkerHeight: Px = Px(24)

  val findingMarkerSize: Px = Px(34)
  val overlayFetchLimit: OverlayFetchLimit = OverlayFetchLimit(
    400
  )
  val overlayRangeFetchLimit: OverlayRangeFetchLimit = OverlayRangeFetchLimit(2000)

  val eventMarkerSize: Px = Px(24)

  val clusterAnimateMax: ClusterAnimateMax = ClusterAnimateMax(1000)

  val siteIconSize: Px = Px(26)
  val playbackWindowHalf: PlaybackWindowHalf = PlaybackWindowHalf(50L)
  val playbackDuration: PlaybackDuration = PlaybackDuration(30.0)

  val playbackFetchSeconds: PlaybackFetchSeconds = PlaybackFetchSeconds(4.0)
  val playbackFetchLimit: PlaybackFetchLimit = PlaybackFetchLimit(2000)

  val playbackLeadSeconds: PlaybackLeadSeconds = PlaybackLeadSeconds(0.5)
  val playbackAreaFadeSeconds: PlaybackAreaFadeSeconds = PlaybackAreaFadeSeconds(0.3)
  val exitAnimMs: ExitAnimMs = ExitAnimMs(350)

  val layerReloadMs: LayerReloadMs = LayerReloadMs(200)

  val rangeReloadMs: RangeReloadMs = RangeReloadMs(250)

  val geoCacheSize: GeoCacheSize = GeoCacheSize(48)
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val geoCacheChars: GeoCacheChars = GeoCacheChars(24L * 1024 * 1024)

  val cardCacheSize: CardCacheSize = CardCacheSize(300)

  val identCacheSize: IdentCacheSize = IdentCacheSize(1000)
  val placeLabelCacheSize: PlaceLabelCacheSize = PlaceLabelCacheSize(5000)

  val tabReloadMs: TabReloadMs = TabReloadMs(150)

  val tabFetch: TabFetch = TabFetch(200)

  val tabPage: TabPage = TabPage(25)

  val libraryPage: LibraryPage = LibraryPage(50)

  val readingFindings: ReadingFindings = ReadingFindings(3)

  val readingOpening: ReadingOpening = ReadingOpening(600)

  val hoverDelayMs: HoverDelayMs = HoverDelayMs(180)

  val countersRefreshMs: CountersRefreshMs = CountersRefreshMs(250)
