import java.io.{ByteArrayInputStream, ByteArrayOutputStream, InputStream}
import java.util.zip.{ZipEntry, ZipOutputStream}

import histmersion.enforcement.SuccessfulResultsCache.*

scalaVersion := sys.env("SCALA_VERSION")

Global / localCacheDirectory := file(sys.env("CACHE_ROOT")) / "local"

Global / cacheStores := {
  val remote = new RemoteStandIn(file(sys.env("CACHE_ROOT")).toPath.resolve("remote"), fileConverter.value)
  val stores = (Global / cacheStores).value :+ remote
  if sys.env.get("GUARDED").contains("true") then histmersion.enforcement.SuccessfulResultsCache.stores(stores)
  else stores
}

def zipOf(entries: Seq[String]): () => Option[InputStream] = () => {
  val bytes = new ByteArrayOutputStream()
  val zip = new ZipOutputStream(bytes)
  entries.foreach { entry =>
    zip.putNextEntry(new ZipEntry(entry))
    zip.write(entry.getBytes("UTF-8"))
    zip.closeEntry()
  }
  zip.close()
  Some(new ByteArrayInputStream(bytes.toByteArray))
}

lazy val predicateLaws = taskKey[Unit]("the laws of the empty packed directory predicates")

predicateLaws := {
  val classes = "${OUT}/jvm/p/classes.sbtdir.zip"
  val laws = Seq(
    "a manifest alone packs nothing" -> packsNothing(Seq(packedManifest)),
    "a zip with no entry packs nothing" -> packsNothing(Seq.empty[String]),
    "directory entries beside the manifest pack nothing" -> packsNothing(Seq("jvm/", packedManifest)),
    "a class beside the manifest is packed" -> !packsNothing(Seq("jvm/p/classes/A.class", packedManifest)),
    "only a .sbtdir.zip output is a packed directory" ->
      (packedDirectory(classes) && !packedDirectory("${OUT}/value/sha256-0/1.json")),
    "a result packing an empty directory restores nothing" ->
      restoresNothing(Seq("${OUT}/value/v.json" -> zipOf(Seq("A")), classes -> zipOf(Seq(packedManifest)))),
    "a result packing a class restores it" -> !restoresNothing(Seq(classes -> zipOf(Seq("A.class", packedManifest)))),
    "a packed directory whose blob is missing is not judged" -> !restoresNothing(Seq(classes -> (() => None))),
    "an output that is no packed directory is not opened" ->
      !restoresNothing(Seq("${OUT}/value/v.json" -> (() => sys.error("opened"))))
  )
  laws.foreach { case (law, holds) => println(s"${if holds then "ok  " else "FAIL"} predicate: $law") }
  if laws.exists(!_._2) then sys.error("a law of the empty packed directory predicates does not hold")
}
