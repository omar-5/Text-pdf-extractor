# PDF Text Extractor (Android)
1. Create a new GitHub repo and push this folder.
2. Open the Actions tab -> "Build APK" run -> download the `PdfTextExtractor-apk` artifact.
3. Unzip, copy app-debug.apk to your phone, install (allow "unknown sources").

Open a PDF in the app to extract its text. Obvious page-number-only lines at the
top or bottom of each page are omitted. Extracted text is grouped under its
physical page number; pages without text or with parsing errors are shown too.
Long-press the extracted text to select and copy it. Use **Save extraction**
to store the current result on the device, then **Load saved** to view it again.
