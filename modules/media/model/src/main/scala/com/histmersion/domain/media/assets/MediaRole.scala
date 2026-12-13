package com.histmersion
package domain.media.assets

enum MediaRole derives CanEqual:
  case Image, AerialView, Plan, LocatorMap, RouteMap, Depiction, Object, Map, Cover, Illustration

  def kind: Asset.Kind = this match
    case LocatorMap | RouteMap | Map                                    => Asset.Kind.Map
    case Plan                                                           => Asset.Kind.Plan
    case Image | AerialView | Depiction | Object | Cover | Illustration => Asset.Kind.Photo

  private[media] def word: String = this match
    case Image        => "image"
    case AerialView   => "aerial-view"
    case Plan         => "plan"
    case LocatorMap   => "locator-map"
    case RouteMap     => "route-map"
    case Depiction    => "depiction"
    case Object       => "object"
    case Map          => "map"
    case Cover        => "cover"
    case Illustration => "illustration"
