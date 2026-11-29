import java.io.File

object SlothLookup {

  def checkouts(repo: File, gitCommonDir: Option[String]): Seq[File] = {
    val here = repo.getAbsoluteFile
    val main = gitCommonDir.map(_.trim).filter(_.nonEmpty).map { d =>
      val f = new File(d)
      (if f.isAbsolute then f else new File(here, d)).getCanonicalFile.getParentFile
    }
    (Seq(here) ++ main).map(r => new File(r.getCanonicalFile.getParentFile, "sloth")).distinct
  }

  def gitCommonDir(repo: File): Option[String] =
    scala.util
      .Try {
        val out = new StringBuilder
        val rc = scala.sys.process
          .Process(Seq("git", "rev-parse", "--git-common-dir"), repo)
          .!(scala.sys.process.ProcessLogger(l => out.append(l), _ => ()))
        if rc == 0 then Some(out.toString.trim) else None
      }
      .toOption
      .flatten
}
