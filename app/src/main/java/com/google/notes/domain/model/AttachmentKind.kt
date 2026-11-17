package com.google.notes.domain.model

enum class AttachmentKind {
    IMAGE,
    TEXT,
    PDF,
    DOCUMENT,
    VIDEO,
    AUDIO,
    OTHER
}

object AttachmentKinds {

    private val TEXT_MIME_TYPES = setOf(
        "application/json",
        "application/xml",
        "application/javascript",
        "application/x-javascript",
        "application/ecmascript",
        "application/x-sh",
        "application/x-shellscript",
        "application/sql",
        "application/x-sql",
        "application/yaml",
        "application/x-yaml",
        "application/toml",
        "application/x-toml",
        "application/graphql",
        "application/xhtml+xml",
        "application/csv",
        "application/x-properties"
    )

    private val TEXT_EXTENSIONS = setOf(
        "txt", "text", "md", "markdown", "mdown", "rst",
        "json", "jsonl", "ndjson", "xml", "yaml", "yml", "toml", "ini", "conf", "cfg",
        "properties", "env", "csv", "tsv", "log", "srt", "vtt", "sub",
        "kt", "kts", "java", "gradle", "py", "js", "jsx", "ts", "tsx", "mjs", "cjs",
        "html", "htm", "css", "scss", "sass", "less",
        "c", "h", "cpp", "hpp", "cc", "cs", "go", "rs", "rb", "php", "swift", "m", "mm",
        "sh", "bash", "zsh", "bat", "cmd", "ps1",
        "sql", "graphql", "gql", "proto", "tex", "bib",
        "gitignore", "gitattributes", "editorconfig", "pro", "pf", "smali"
    )

    private val TEXT_FILE_NAMES = setOf(
        "readme", "license", "licence", "notice", "authors", "contributors",
        "makefile", "dockerfile", "jenkinsfile", "gemfile", "rakefile", "procfile",
        "changelog", "todo", "notes"
    )

    private val DOCUMENT_MIME_TYPES = setOf(
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.openxmlformats-officedocument.presentationml.template",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.template",
        "application/vnd.oasis.opendocument.text",
        "application/vnd.oasis.opendocument.spreadsheet",
        "application/vnd.oasis.opendocument.presentation",
        "application/vnd.ms-word",
        "application/vnd.ms-excel",
        "application/vnd.ms-powerpoint",
        "application/msword",
        "application/epub+zip",
        "application/x-rtf",
        "text/rtf"
    )

    private val DOCUMENT_EXTENSIONS = setOf(
        "docx", "doc", "dotx", "odt", "ott", "rtf",
        "pptx", "ppt", "potx", "odp", "otp",
        "xlsx", "xls", "xltx", "ods", "ots",
        "epub"
    )

    fun of(mimeType: String?, fileName: String): AttachmentKind {
        val mime = mimeType?.lowercase()?.substringBefore(';')?.trim()
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val bareName = fileName.lowercase()

        return when {
            mime != null && mime.startsWith("image/") -> AttachmentKind.IMAGE
            mime != null && mime.startsWith("video/") -> AttachmentKind.VIDEO
            mime != null && mime.startsWith("audio/") -> AttachmentKind.AUDIO
            mime == "application/pdf" || extension == "pdf" -> AttachmentKind.PDF

            mime != null && mime in DOCUMENT_MIME_TYPES -> AttachmentKind.DOCUMENT
            extension in DOCUMENT_EXTENSIONS -> AttachmentKind.DOCUMENT

            mime != null && mime.startsWith("text/") -> AttachmentKind.TEXT
            mime != null && mime in TEXT_MIME_TYPES -> AttachmentKind.TEXT
            extension in TEXT_EXTENSIONS -> AttachmentKind.TEXT
            bareName in TEXT_FILE_NAMES -> AttachmentKind.TEXT

            else -> AttachmentKind.OTHER
        }
    }
}