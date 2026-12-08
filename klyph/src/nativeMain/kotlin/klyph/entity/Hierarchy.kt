package klyph.entity

/** Links a child entity to its parent. Maintained only by [World.setParent] and [World.removeParent]. */
internal class Parent(var entity: Entity) {
    override fun toString(): String = "Parent($entity)"

    companion object : ComponentType<Parent>("Parent")
}

/** Children of an entity in attach order. Removed from the entity when the last child leaves. */
internal class Children {
    var entities: LongArray = LongArray(INITIAL_CAPACITY)
        private set

    var size: Int = 0
        private set

    fun add(entity: Entity) {
        if (size == entities.size) entities = entities.copyOf(size * 2)
        entities[size++] = entity.raw
    }

    fun remove(entity: Entity) {
        val raw = entity.raw
        for (i in 0 until size) {
            if (entities[i] == raw) {
                val remaining = size - i - 1
                if (remaining > 0) entities.copyInto(entities, i, i + 1, size)
                size--
                return
            }
        }
    }

    fun toList(): List<Entity> = List(size) { Entity(entities[it]) }

    override fun toString(): String = "Children(size=$size)"

    companion object : ComponentType<Children>("Children") {
        private const val INITIAL_CAPACITY = 4
    }
}
