package net.monacraft.spellforge.paper;
import org.junit.jupiter.api.Test;import org.junit.jupiter.api.io.TempDir;import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;import java.util.*;import net.monacraft.spellforge.equipment.*;
class MagicEquipmentPersistenceTest {
 @TempDir Path temp;
 @Test void persistsLinksAndSetsWithoutItemDataAndRejectsStaleWrites()throws Exception{UUID owner=UUID.randomUUID();String item=UUID.randomUUID().toString();var desired=MagicEquipmentState.empty().equip(EquipmentDefinitions.Slot.RING_I,item).configure(item,EquipmentSettings.defaults().with("cooldown","3")).saveSet("ボス戦");Path path=temp.resolve("rig.sqlite");try(var db=new SpellDatabase(path)){assertEquals(0,db.magicEquipment(owner).revision());assertEquals(1,db.saveMagicEquipment(owner,0,desired).revision());assertThrows(SpellDatabase.OptimisticConflict.class,()->db.saveMagicEquipment(owner,0,MagicEquipmentState.empty()));assertEquals(desired,db.magicEquipment(owner).state());assertTrue(db.magicEquipment(UUID.randomUUID()).state().slots().isEmpty());}try(var db=new SpellDatabase(path)){assertEquals(desired,db.magicEquipment(owner).state());assertEquals(1,db.magicEquipment(owner).revision());}}
}
