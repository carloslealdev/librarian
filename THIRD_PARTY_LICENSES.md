# Third-party licenses

Ereader (`dev.carlos.ereader`) is distributed as an APK outside any app store, so this repository is
the only notice surface a user receives: the texts below are reproduced in full rather than linked.
The app's **own** code is MIT-licensed — see [LICENSE](LICENSE). Everything listed here belongs to
someone else and keeps its own license.

Reviewed on 2026-12-12 (M7a/T3) against the dependency set pinned in
[`Ereader/gradle/libs.versions.toml`](Ereader/gradle/libs.versions.toml). The same Readium notice is
also shown inside the app (**Settings → About → Open-source licenses**).

## Readium Kotlin Toolkit 3.4.0 — BSD-3-Clause

The EPUB engine. Four modules are bundled, all published as `org.readium.kotlin-toolkit:<module>:3.4.0`:

- `readium-shared`
- `readium-streamer`
- `readium-navigator`
- `readium-navigator-web-reflowable`

**Modified file.** This app ships a patched copy of the toolkit's
`reflowable-injectable-script.js` (the reflowable navigator's injectable script), vendored at
[`Ereader/app/src/main/assets/readium/navigator/web/internals/generated/reflowable-injectable-script.js`](Ereader/app/src/main/assets/readium/navigator/web/internals/generated/reflowable-injectable-script.js).
The patch is a one-line zoom fallback (`currentCSSZoom || 1`) at each zoom read, working around
upstream issue [readium/kotlin-toolkit#855](https://github.com/readium/kotlin-toolkit/issues/855):
on WebView below Chromium 128 the property does not exist, the selection rectangle became `NaN`, and
the Copy / Highlight / Note actions silently did nothing. The modified file is covered by the same
BSD-3-Clause license as the toolkit it comes from.

**Notice provenance.** The text below is copied byte-for-byte from Readium's license file (the one
the published POM names for `org.readium.kotlin-toolkit:*` 3.4.0), via the constant the app itself
renders, `READIUM_LICENSE_TEXT` in
[`Ereader/app/src/main/java/dev/carlos/ereader/ui/settings/ReadiumLicense.kt`](Ereader/app/src/main/java/dev/carlos/ereader/ui/settings/ReadiumLicense.kt).
Note the copyright year: **2017**, Readium — not the release year of the version we ship. It is
copied, never re-typed, and pinned by `ReadiumLicenseContractTest` and
`ThirdPartyNoticesContractTest`.

### License text (verbatim)

```text
BSD 3-Clause License

Copyright (c) 2017, Readium
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

* Redistributions of source code must retain the above copyright notice, this
  list of conditions and the following disclaimer.

* Redistributions in binary form must reproduce the above copyright notice,
  this list of conditions and the following disclaimer in the documentation
  and/or other materials provided with the distribution.

* Neither the name of the copyright holder nor the names of its
  contributors may be used to endorse or promote products derived from
  this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

### Font assets bundled with the toolkit

The Readium navigator artifact also bundles font files, which end up in the APK:

- `AccessibleDfA.otf` — Copyright (c) Orange 2015, licensed under the SIL Open Font License 1.1.
- `iAWriterDuospace-Regular.ttf` — IBM Plex Typeface, Copyright © 2017 IBM Corp., licensed under the
  SIL Open Font License 1.1.
- `OpenDyslexic-Regular.otf` — bundled by the toolkit without a license file inside the artifact; no
  notice text is reproduced here for it.

The full SIL Open Font License 1.1 texts for the first two ship inside the toolkit's own assets
(`assets/readium/readium-css/fonts/LICENSE-AccessibleDfa` and `LICENSE-IaWriterDuospace.md`) and are
packaged into the APK unchanged.

## AndroidX, media3 and Kotlin — Apache-2.0

The rest of the stack is Apache-2.0 licensed:

- **AndroidX** — `core-ktx`, `activity-compose`, `lifecycle-runtime-ktx`,
  `lifecycle-viewmodel-compose`, `navigation-compose`, `room-runtime` / `room-ktx`,
  `datastore-preferences`, `documentfile`, and the Jetpack Compose UI/Material 3 runtime and
  tooling artifacts (via the Compose BOM).
- **media3** — `androidx.media3:media3-exoplayer` and its transitive artifacts, pulled in by the
  Readium navigator. (These are also what contributes the `ACCESS_NETWORK_STATE` and `WAKE_LOCK`
  permissions that appear in the installed app; see
  [`docs/DATA_SAFETY.md`](docs/DATA_SAFETY.md).)
- **Kotlin and kotlinx** — the Kotlin standard library, `kotlinx-coroutines` and
  `kotlinx-serialization` (the latter two used for background work and for the backup/annotations
  JSON), pulled in by the app and its dependencies.

**Notice provenance.** The license text below is a verbatim copy of the Apache License 2.0 as
distributed in the Android SDK on the build machine:
`%LOCALAPPDATA%\Android\Sdk\platform-tools\NOTICE.txt`, lines 6–206 (the canonical Apache text,
including the appendix, up to its final line "limitations under the License."). Nothing in it was
re-typed or edited.

### License text (verbatim)

```text
                                 Apache License
                           Version 2.0, January 2004
                        http://www.apache.org/licenses/

   TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION

   1. Definitions.

      "License" shall mean the terms and conditions for use, reproduction,
      and distribution as defined by Sections 1 through 9 of this document.

      "Licensor" shall mean the copyright owner or entity authorized by
      the copyright owner that is granting the License.

      "Legal Entity" shall mean the union of the acting entity and all
      other entities that control, are controlled by, or are under common
      control with that entity. For the purposes of this definition,
      "control" means (i) the power, direct or indirect, to cause the
      direction or management of such entity, whether by contract or
      otherwise, or (ii) ownership of fifty percent (50%) or more of the
      outstanding shares, or (iii) beneficial ownership of such entity.

      "You" (or "Your") shall mean an individual or Legal Entity
      exercising permissions granted by this License.

      "Source" form shall mean the preferred form for making modifications,
      including but not limited to software source code, documentation
      source, and configuration files.

      "Object" form shall mean any form resulting from mechanical
      transformation or translation of a Source form, including but
      not limited to compiled object code, generated documentation,
      and conversions to other media types.

      "Work" shall mean the work of authorship, whether in Source or
      Object form, made available under the License, as indicated by a
      copyright notice that is included in or attached to the work
      (an example is provided in the Appendix below).

      "Derivative Works" shall mean any work, whether in Source or Object
      form, that is based on (or derived from) the Work and for which the
      editorial revisions, annotations, elaborations, or other modifications
      represent, as a whole, an original work of authorship. For the purposes
      of this License, Derivative Works shall not include works that remain
      separable from, or merely link (or bind by name) to the interfaces of,
      the Work and Derivative Works thereof.

      "Contribution" shall mean any work of authorship, including
      the original version of the Work and any modifications or additions
      to that Work or Derivative Works thereof, that is intentionally
      submitted to Licensor for inclusion in the Work by the copyright owner
      or by an individual or Legal Entity authorized to submit on behalf of
      the copyright owner. For the purposes of this definition, "submitted"
      means any form of electronic, verbal, or written communication sent
      to the Licensor or its representatives, including but not limited to
      communication on electronic mailing lists, source code control systems,
      and issue tracking systems that are managed by, or on behalf of, the
      Licensor for the purpose of discussing and improving the Work, but
      excluding communication that is conspicuously marked or otherwise
      designated in writing by the copyright owner as "Not a Contribution."

      "Contributor" shall mean Licensor and any individual or Legal Entity
      on behalf of whom a Contribution has been received by Licensor and
      subsequently incorporated within the Work.

   2. Grant of Copyright License. Subject to the terms and conditions of
      this License, each Contributor hereby grants to You a perpetual,
      worldwide, non-exclusive, no-charge, royalty-free, irrevocable
      copyright license to reproduce, prepare Derivative Works of,
      publicly display, publicly perform, sublicense, and distribute the
      Work and such Derivative Works in Source or Object form.

   3. Grant of Patent License. Subject to the terms and conditions of
      this License, each Contributor hereby grants to You a perpetual,
      worldwide, non-exclusive, no-charge, royalty-free, irrevocable
      (except as stated in this section) patent license to make, have made,
      use, offer to sell, sell, import, and otherwise transfer the Work,
      where such license applies only to those patent claims licensable
      by such Contributor that are necessarily infringed by their
      Contribution(s) alone or by combination of their Contribution(s)
      with the Work to which such Contribution(s) was submitted. If You
      institute patent litigation against any entity (including a
      cross-claim or counterclaim in a lawsuit) alleging that the Work
      or a Contribution incorporated within the Work constitutes direct
      or contributory patent infringement, then any patent licenses
      granted to You under this License for that Work shall terminate
      as of the date such litigation is filed.

   4. Redistribution. You may reproduce and distribute copies of the
      Work or Derivative Works thereof in any medium, with or without
      modifications, and in Source or Object form, provided that You
      meet the following conditions:

      (a) You must give any other recipients of the Work or
          Derivative Works a copy of this License; and

      (b) You must cause any modified files to carry prominent notices
          stating that You changed the files; and

      (c) You must retain, in the Source form of any Derivative Works
          that You distribute, all copyright, patent, trademark, and
          attribution notices from the Source form of the Work,
          excluding those notices that do not pertain to any part of
          the Derivative Works; and

      (d) If the Work includes a "NOTICE" text file as part of its
          distribution, then any Derivative Works that You distribute must
          include a readable copy of the attribution notices contained
          within such NOTICE file, excluding those notices that do not
          pertain to any part of the Derivative Works, in at least one
          of the following places: within a NOTICE text file distributed
          as part of the Derivative Works; within the Source form or
          documentation, if provided along with the Derivative Works; or,
          within a display generated by the Derivative Works, if and
          wherever such third-party notices normally appear. The contents
          of the NOTICE file are for informational purposes only and
          do not modify the License. You may add Your own attribution
          notices within Derivative Works that You distribute, alongside
          or as an addendum to the NOTICE text from the Work, provided
          that such additional attribution notices cannot be construed
          as modifying the License.

      You may add Your own copyright statement to Your modifications and
      may provide additional or different license terms and conditions
      for use, reproduction, or distribution of Your modifications, or
      for any such Derivative Works as a whole, provided Your use,
      reproduction, and distribution of the Work otherwise complies with
      the conditions stated in this License.

   5. Submission of Contributions. Unless You explicitly state otherwise,
      any Contribution intentionally submitted for inclusion in the Work
      by You to the Licensor shall be under the terms and conditions of
      this License, without any additional terms or conditions.
      Notwithstanding the above, nothing herein shall supersede or modify
      the terms of any separate license agreement you may have executed
      with Licensor regarding such Contributions.

   6. Trademarks. This License does not grant permission to use the trade
      names, trademarks, service marks, or product names of the Licensor,
      except as required for reasonable and customary use in describing the
      origin of the Work and reproducing the content of the NOTICE file.

   7. Disclaimer of Warranty. Unless required by applicable law or
      agreed to in writing, Licensor provides the Work (and each
      Contributor provides its Contributions) on an "AS IS" BASIS,
      WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
      implied, including, without limitation, any warranties or conditions
      of TITLE, NON-INFRINGEMENT, MERCHANTABILITY, or FITNESS FOR A
      PARTICULAR PURPOSE. You are solely responsible for determining the
      appropriateness of using or redistributing the Work and assume any
      risks associated with Your exercise of permissions under this License.

   8. Limitation of Liability. In no event and under no legal theory,
      whether in tort (including negligence), contract, or otherwise,
      unless required by applicable law (such as deliberate and grossly
      negligent acts) or agreed to in writing, shall any Contributor be
      liable to You for damages, including any direct, indirect, special,
      incidental, or consequential damages of any character arising as a
      result of this License or out of the use or inability to use the
      Work (including but not limited to damages for loss of goodwill,
      work stoppage, computer failure or malfunction, or any and all
      other commercial damages or losses), even if such Contributor
      has been advised of the possibility of such damages.

   9. Accepting Warranty or Additional Liability. While redistributing
      the Work or Derivative Works thereof, You may choose to offer,
      and charge a fee for, acceptance of support, warranty, indemnity,
      or other liability obligations and/or rights consistent with this
      License. However, in accepting such obligations, You may act only
      on Your own behalf and on Your sole responsibility, not on behalf
      of any other Contributor, and only if You agree to indemnify,
      defend, and hold each Contributor harmless for any liability
      incurred by, or claims asserted against, such Contributor by reason
      of your accepting any such warranty or additional liability.

   END OF TERMS AND CONDITIONS

   APPENDIX: How to apply the Apache License to your work.

      To apply the Apache License to your work, attach the following
      boilerplate notice, with the fields enclosed by brackets "[]"
      replaced with your own identifying information. (Don't include
      the brackets!)  The text should be enclosed in the appropriate
      comment syntax for the file format. We also recommend that a
      file or class name and description of purpose be included on the
      same "printed page" as the copyright notice for easier
      identification within third-party archives.

   Copyright [yyyy] [name of copyright owner]

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
```

## Other artifacts

- **Android framework APIs** (`android.graphics.pdf.PdfRenderer`, Storage Access Framework, Compose
  is AndroidX above) are part of the Android platform and are not redistributed by this app.
- Development-only dependencies — JUnit, `sqlite-jdbc` for the JVM migration tests, the Compose
  testing artifacts — are used to build and test the app and are **not** packaged in the APK.

If you find a component in the APK that is missing from this file, please open an issue.
