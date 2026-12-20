package histmersion.enforcement

object PluginRepositoryChecks {
  def run(): Unit = {
    val library = PluginRepository.Coordinate("org.example", "library_3", "1.0")
    assert(PluginRepository.contract(Seq(library.line)) == Seq(library))
    assert(library.path == "org/example/library_3/1.0/library_3-1.0")
    def refuses(work: => Unit): Unit = {
      val refused = try { work; false }
      catch { case _: IllegalArgumentException => true }
      assert(refused)
    }
    refuses { PluginRepository.contract(Nil); () }
    refuses { PluginRepository.contract(Seq(library.line, library.line)); () }
    refuses { PluginRepository.contract(Seq("../escape:a:1")); () }
    refuses(PluginRepository.checked(Seq(library), Seq(library.copy(revision = "2.0"))))
    refuses(PluginRepository.checked(Seq(library), Nil))
    refuses(PluginRepository.checked(Seq(library), Seq(library, library.copy(revision = "2.0"))))
    PluginRepository.checked(Seq(library), Seq(library))
    val platform = library.copy(artifact = "platform_3")
    assert(PluginRepository.pom(platform, Seq(library)).contains("<packaging>pom</packaging>"))
    assert(PluginRepository.pom(platform, Seq(library)).contains("<artifactId>library_3</artifactId>"))
    assert(
      PluginRepository.checksum(Array.emptyByteArray, "SHA-256") ==
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    )
  }
}
