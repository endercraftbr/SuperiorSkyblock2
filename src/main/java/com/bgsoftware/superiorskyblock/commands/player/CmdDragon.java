package com.bgsoftware.superiorskyblock.commands.player;

import com.bgsoftware.superiorskyblock.SuperiorSkyblockPlugin;
import com.bgsoftware.superiorskyblock.api.island.Island;
import com.bgsoftware.superiorskyblock.api.service.dragon.DragonBattleResetResult;
import com.bgsoftware.superiorskyblock.api.service.dragon.DragonBattleService;
import com.bgsoftware.superiorskyblock.api.wrappers.SuperiorPlayer;
import com.bgsoftware.superiorskyblock.commands.ISuperiorCommand;
import com.bgsoftware.superiorskyblock.commands.arguments.CommandArguments;
import com.bgsoftware.superiorskyblock.commands.arguments.IslandArgument;
import com.bgsoftware.superiorskyblock.core.LazyReference;
import com.bgsoftware.superiorskyblock.core.messages.Message;
import com.bgsoftware.superiorskyblock.player.PlayerLocales;
import com.bgsoftware.superiorskyblock.world.Dimensions;
import org.bukkit.command.CommandSender;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class CmdDragon implements ISuperiorCommand {

    private static final LazyReference<DragonBattleService> dragonBattleService = new LazyReference<DragonBattleService>() {
        @Override
        protected DragonBattleService create() {
            return SuperiorSkyblockPlugin.getPlugin().getServices().getService(DragonBattleService.class);
        }
    };

    @Override
    public List<String> getAliases() {
        return Collections.singletonList("dragon");
    }

    @Override
    public String getPermission() {
        return "superior.island.dragon.reset";
    }

    @Override
    public String getUsage(Locale locale) {
        return "dragon reset";
    }

    @Override
    public String getDescription(Locale locale) {
        return Message.COMMAND_DESCRIPTION_DRAGON.getMessage(locale);
    }

    @Override
    public int getMinArgs() {
        return 2;
    }

    @Override
    public int getMaxArgs() {
        return 2;
    }

    @Override
    public boolean canBeExecutedByConsole() {
        return false;
    }

    @Override
    public void execute(SuperiorSkyblockPlugin plugin, CommandSender sender, String[] args) {
        java.util.Locale locale = PlayerLocales.getLocale(sender);

        if (!args[1].equalsIgnoreCase("reset")) {
            Message.COMMAND_USAGE.send(sender, locale, plugin.getCommands().getLabel() + " " + getUsage(locale));
            return;
        }

        IslandArgument arguments = CommandArguments.getSenderIsland(plugin, sender);
        Island island = arguments.getIsland();
        if (island == null)
            return;

        SuperiorPlayer superiorPlayer = arguments.getSuperiorPlayer();
        DragonBattleResetResult result = dragonBattleService.get().resetEnderDragonBattle(island, Dimensions.THE_END);

        switch (result) {
            case SUCCESS:
                Message.DRAGON_RESET_SUCCESS.send(superiorPlayer);
                break;
            case DRAGON_BATTLES_DISABLED:
                Message.DRAGON_RESET_DISABLED.send(superiorPlayer);
                break;
            case WORLD_NOT_UNLOCKED:
                Message.DRAGON_RESET_WORLD_NOT_UNLOCKED.send(superiorPlayer);
                break;
            case WORLD_NOT_GENERATED:
                Message.DRAGON_RESET_WORLD_NOT_GENERATED.send(superiorPlayer);
                break;
        }
    }

    @Override
    public List<String> tabComplete(SuperiorSkyblockPlugin plugin, CommandSender sender, String[] args) {
        if (args.length == 2)
            return Collections.singletonList("reset");
        return Collections.emptyList();
    }

}
