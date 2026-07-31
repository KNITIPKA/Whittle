package android.net

import android.os.Parcel

object TestUri : Uri() {
    override fun isHierarchical(): Boolean = false
    override fun isOpaque(): Boolean = false
    override fun isAbsolute(): Boolean = false
    override fun isRelative(): Boolean = false
    override fun getScheme(): String = "content"
    override fun getSchemeSpecificPart(): String = ""
    override fun getAuthority(): String = ""
    override fun getPath(): String = ""
    override fun getQuery(): String = ""
    override fun getFragment(): String = ""
    override fun getPathSegments(): List<String> = emptyList()
    override fun getLastPathSegment(): String? = null
    override fun toString(): String = "content://test/1"
    override fun buildUpon(): Builder? = null
    override fun compareTo(other: Uri?): Int = 0
    override fun describeContents(): Int = 0
    override fun writeToParcel(dest: Parcel, flags: Int) {}
    override fun getEncodedAuthority(): String? = null
    override fun getEncodedFragment(): String? = null
    override fun getEncodedPath(): String? = null
    override fun getEncodedQuery(): String? = null
    override fun getEncodedSchemeSpecificPart(): String? = null
    override fun getEncodedUserInfo(): String? = null
    override fun getHost(): String? = null
    override fun getPort(): Int = -1
    override fun getUserInfo(): String? = null
}
