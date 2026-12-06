package safety.javafile

import java.io.File

object JavaFile:
  def make(path: String): File = new File(path)
