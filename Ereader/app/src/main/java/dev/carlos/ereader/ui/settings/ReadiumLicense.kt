package dev.carlos.ereader.ui.settings

/**
 * The BSD-3-Clause notice Readium publishes its Kotlin toolkit under (M6/T17, S16).
 *
 * VERBATIM, and that is the whole point of this file. A license notice is a legal artifact: paraphrasing it, or
 * writing it "from memory", produces a document that reads correct and is not — the same class of error as a
 * privacy claim invented rather than measured. The text below was copied from the license file itself
 * (`https://github.com/readium/kotlin-toolkit/blob/main/LICENSE`, the URL the published POM names for
 * `org.readium.kotlin-toolkit:*` 3.4.0, whose `<licenses>` block declares `BSD-3-Clause license`).
 *
 * Note the copyright line: **2017**, Readium — not the release year of the version we ship (3.4.0). That is exactly
 * the detail a re-typed notice gets wrong.
 *
 * The literal is indented for readability and de-indented with [trimIndent], which removes the shared four spaces
 * and nothing else: the bullet continuation lines keep their own extra two spaces, so the rendered text is
 * character-identical to the source. `ReadiumLicenseContractTest` pins the clauses, the disclaimer and the exact
 * copyright line, and fails if anyone edits the wording.
 */
internal val READIUM_LICENSE_TEXT: String = """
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
""".trimIndent()

/** The library the notice above covers, with the version this app pins. */
internal const val READIUM_LICENSE_ATTRIBUTION: String =
    "Readium Kotlin Toolkit 3.4.0 — readium-shared, readium-streamer, readium-navigator, " +
        "readium-navigator-web-reflowable. This app also ships a patched copy of the toolkit's " +
        "reflowable-injectable-script.js (a one-line zoom fallback, " +
        "readium/kotlin-toolkit#855), covered by the same license."
