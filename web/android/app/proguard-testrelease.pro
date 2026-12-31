# Only with -PtestRelease: what the tests on a phone and their own libraries use of the libraries that the app brings along.
# The app's code is shrunk and optimised as ever. (Found with a list of what the test APK names and the app no longer has.)
-keep class androidx.tracing.Trace { *; }
-keep class androidx.concurrent.futures.** { *; }
-keep class com.google.common.util.concurrent.ListenableFuture { *; }
-keep class androidx.lifecycle.Lifecycle** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
