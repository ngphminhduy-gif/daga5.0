# NPC bán gà (FancyNpcs + DeluxeMenus + Vault)

1. Chép extras/DeluxeMenus/ga_shop.yml vào plugins/DeluxeMenus/gui_menus/
   và khai báo trong plugins/DeluxeMenus/config.yml:
       gui_menus:
         ga_shop:
           file: ga_shop.yml
   Gõ /dm reload, thử /gashop.
2. Tạo NPC (đứng chỗ muốn đặt):
       /npc create ban_ga --type VILLAGER
       /npc displayname ban_ga <gradient:#ff3d00:#ffd600><bold>Chủ Chợ Gà</bold></gradient>
       /npc action ban_ga RIGHT_CLICK add player_command gashop
   (muốn chuột trái cũng mở: thay RIGHT_CLICK bằng ANY_CLICK)
3. Giá trong menu phải khớp breeds.<giống>.price trong plugins/DaGa/config.yml.
