package app.ajimi.data

/**
 * Ce qu'on modifie a été supprimé pendant ce temps, souvent par un autre membre (AJI-128). L'enregistrer créerait un double
 * sans ses visites, et le rétablir en silence déferait une suppression voulue.
 */
class DeletedMeanwhileException : Exception("Supprimé entre-temps")

/** [found], l'élément [id] à modifier ; `null` seulement pour une création. @throws DeletedMeanwhileException s'il n'est plus là. */
internal fun <T : Any> toEdit(id: String?, found: T?): T? = found ?: if (id == null) null else throw DeletedMeanwhileException()
