package org.crpth.cake

data class SourcePos(val file: String, val line: Int, val col: Int) {
    override fun toString() = "$file:$line:$col"
}