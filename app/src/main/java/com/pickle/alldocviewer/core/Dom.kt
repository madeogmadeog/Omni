package com.pickle.alldocviewer.core

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Thin helpers over the JDK/Android DOM parser. */
object Dom {

    fun parse(bytes: ByteArray): Document {
        return try {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = true
            factory.isCoalescing = false
            factory.isExpandEntityReferences = false
            factory.isIgnoringComments = true
            trySetFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
            trySetFeature(factory, "http://xml.org/sax/features/external-general-entities", false)
            trySetFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false)
            factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        } catch (e: Exception) {
            throw CorruptDocumentException("XML을 해석할 수 없습니다: ${e.message}", e)
        }
    }

    private fun trySetFeature(factory: DocumentBuilderFactory, name: String, value: Boolean) {
        runCatching { factory.setFeature(name, value) }
    }

    fun name(node: Node): String = node.localName ?: node.nodeName.substringAfter(':')

    fun children(node: Node): List<Element> {
        val out = ArrayList<Element>()
        var child = node.firstChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) out.add(child as Element)
            child = child.nextSibling
        }
        return out
    }

    fun firstChild(element: Element, localName: String): Element? =
        children(element).firstOrNull { name(it) == localName }

    fun descendants(element: Element, localName: String): List<Element> {
        val out = ArrayList<Element>()
        collect(element, localName, out)
        return out
    }

    private fun collect(node: Node, localName: String, out: MutableList<Element>) {
        var child = node.firstChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) {
                val e = child as Element
                if (name(e) == localName) out.add(e)
                collect(e, localName, out)
            }
            child = child.nextSibling
        }
    }

    fun attr(element: Element, localName: String): String? {
        val attrs = element.attributes
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            val n = a.localName ?: a.nodeName.substringAfter(':')
            if (n == localName) return a.nodeValue
        }
        return null
    }

    fun text(element: Element): String = element.textContent ?: ""
}
