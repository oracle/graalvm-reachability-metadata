# GraalVM tickets

The GraalVM tickets that the repository's workarounds for GraalVM and Native
Image defects cite (§root/PRCPL-graalvm-workaround-tickets), under their Jira
IDs. Each entry below is a snapshot of the ticket's public fields, written by
`grund fetch graal/GR-<number>` from the repository root; refresh one by
fetching it again rather than editing it by hand.

## GR-38579: Implement SubstrateThreadMXBean#dumpAllThreads

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/4714

## GR-48702: Resource handling is not correct due to our substitutions

- Status: In Progress
- Resolution: Unresolved
- Fix versions: none
- Public links: none

## GR-65388: Type not found during analysis when treating "name" as "type"

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: none

## GR-72683: VirtualThreadSchedulerMXBean is unavailable as it "is not a platform management interface"

- Status: In Progress
- Resolution: Unresolved
- Fix versions: none
- Public links: none

## GR-73955: Improve Missing*RegistrationErrors for conditions

- Status: In Progress
- Resolution: Unresolved
- Fix versions: none
- Public links: none

## GR-75812: Native tracing reports type access missing when constructor metadata is the actual missing access

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: none

## GR-77787: Implement java.lang.instrument for crema

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: none

## GR-80250: Add CI coverage for Gradle builds using SVM libjvm-based java

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: none

## GR-80256: Native Image retains Netty NetUtil.LOOPBACK_IF network interface during build-time initialization

- Status: In Progress
- Resolution: Unresolved
- Fix versions: none
- Public links: none

## GR-80923: \[Native Image\] Agent in conditional mode writes resource `bundle` entries without their inferred `typeReached` condition

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14799

## GR-80926: \[Native Image\] Conditional agent writes a method reference's hidden class (Host$$Lambda/0x...) as the typeReached condition

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14801

## GR-80927: \[Native Image\] getPlatformMBeanServer() fails under --exact-reachability-metadata, even with --enable-monitoring=jmxserver

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14802

## GR-80931: \[Native Image 25.0\] TypeNotFoundError in buildRuntimeMetadata for a linkage error of a class whose typeReached condition is never reached

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14805

## GR-80932: \[Native Image\] Unlinkable ServiceLoader provider crashes the builder: "reachable during compilation, but was not seen during Bytecode parsing"

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14717

## GR-80933: \[Native Image 25.0\] Signer certificates of a class registered for reflection are not scanned by the analysis: "Type not found during analysis: X509CertInfo"

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14806

## GR-80934: \[Native Image\] JDK methods report internal `@com.oracle.svm.shared.Uninterruptible` via reflection; `Class.forName` on it fails with `class-for-name-respects-class-loader`

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14807

## GR-80935: \[Native Image\] Hello world fails to build with -H:-SimulateClassInitializer: "The origin of the constant ... should have been registered before"

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14808

## GR-80937: \[Native Image\] JNI DetachCurrentThread detaches a thread with Java frames on its stack; returning to Java fails with "Must either be at a safepoint or in native mode"

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14809

## GR-80945: \[Native Image\] ClassLoader.registerAsParallelCapable() returns false for every class loader, even a direct ClassLoader subclass

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14811

## GR-80946: \[Native Image\] The image builder instantiates the application's System.LoggerFinder provider, which then fails the build from the image heap

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14812

## GR-81035: \[Native Image\] -H:AdditionalSecurityProviders does not verify a provider installed at run time, so its javax.crypto services always fail although the error recommends the option

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14846

## GR-81040: \[Native Image\] Proxy.newProxyInstance rejects a class loader that sees the interfaces through delegation, which the JVM accepts

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14849

## GR-81042: \[Native Image\] FromReflectedMethod and FromReflectedField return a null ID without reporting a missing JNI registration

- Status: Open
- Resolution: Unresolved
- Fix versions: none
- Public links: https://github.com/oracle/graal/issues/14852
