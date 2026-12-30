scalaVersion := sys.env("SCALA_VERSION")

Global / localCacheDirectory := file(sys.env("CACHE_ROOT")) / "local"

Global / cacheStores := {
  val remote = new RemoteStandIn(file(sys.env("CACHE_ROOT")).toPath.resolve("remote"), fileConverter.value)
  val stores = (Global / cacheStores).value :+ remote
  if sys.env.get("CACHE_FAILURES").contains("true") then stores
  else histmersion.enforcement.SuccessfulResultsCache.stores(stores)
}
