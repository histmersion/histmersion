# Architecture test dependencies

arch4s 0.1.0 (`arch4s-core`, `arch4s-lang`, `arch4s-library`, `arch4s-importer`),
by Mateusz Kubuszok, is licensed under Apache-2.0:
<https://github.com/kubuszok/arch4s/blob/master/LICENSE>.

The importer uses Scala's TASTy inspector and compiler, pinned to the application's
Scala version (3.10.2-RC2), rather than arch4s's build version (3.9.0).
`TastyImportSuite` imports the application's compiled `TopLevel` type to check this
combination. The artifacts currently resolve from the owner's local Ivy publication.

These dependencies run only in the forked JVM architecture tests. They are absent
from both application native images and need no native reachability metadata.
Documentation: <https://arch4s.readthedocs.io/en/latest/>.
