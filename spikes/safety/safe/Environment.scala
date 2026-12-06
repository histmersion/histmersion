package safety.safeenvironment

object Environment:
  def get(name: String): String = System.getenv(name)
