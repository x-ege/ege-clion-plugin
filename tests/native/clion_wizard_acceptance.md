# CLion project-wizard regression

Use the built plugin ZIP in a disposable CLion profile (both the oldest supported
IDE and a current IDE where possible). This is a GUI regression, not covered
by the standalone resource-copy smoke launcher.

1. Open **New Project → C++ → Xege (EGE)**. Choose a new empty path containing
   spaces and non-ASCII characters. Choose the default source option and
   Hello World, then Create.
2. Wait for file generation and CMake configuration to complete. The generated
   root CMakeLists.txt must be linked automatically; no manual **Load CMake
   Project** action should be required. Verify the executable target/run
   configuration exists.
3. Build, run the executable through its IDE run configuration, and close the
   native EGE window normally. Check the IDE log for new internal errors,
   particularly a write-unsafe modality exception from VFS refresh/PSI.
4. Repeat with the precompiled SDK option, where offered for the current
   platform/toolchain. Verify the native CMake link and executable target.
5. Cancel creation while the copy task is still running, if possible; no
   CMake linking should be triggered on cancellation. A cancelled partial
   output directory is disposable and should not be used for the next run.

Record the exact plugin ZIP SHA-256, IDE version, mode, build/run result, and
any error details. Do not claim a passed wizard regression from resource-copy
or standalone CMake tests alone.
