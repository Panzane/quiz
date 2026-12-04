package com.panzane.quiz.net

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter

/** Matrice du QR code encodant [content], avec une petite marge blanche. */
fun qrMatrix(content: String): BitMatrix =
    QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))

/** QR code noir sur blanc au format SVG, pour la page TV. */
fun qrSvg(content: String): String {
    val m = qrMatrix(content)
    val path = StringBuilder()
    for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) path.append("M$x ${y}h1v1h-1z")
    return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${m.width} ${m.height}" shape-rendering="crispEdges">""" +
        """<rect width="100%" height="100%" fill="#fff"/><path d="$path" fill="#000"/></svg>"""
}
