package android.util

object Xml {
    fun newPullParser(): org.xmlpull.v1.XmlPullParser = org.kxml2.io.KXmlParser()
}
