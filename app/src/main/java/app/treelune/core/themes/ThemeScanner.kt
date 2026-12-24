package app.treelune.core.themes

import app.treelune.themes.blueprint.BlueprintTheme
import app.treelune.themes.cosy.CosyTheme
import app.treelune.themes.default.DefaultTheme
import app.treelune.themes.eink.EinkTheme
import app.treelune.themes.ink.InkTheme
import app.treelune.themes.metro.MetroTheme
import app.treelune.themes.paper.PaperTheme
import app.treelune.themes.retro.RetroTheme
import app.treelune.themes.swiss.SwissTheme

/**
 * ThemeScanner - Discovery pattern for themes
 * 
 * Registry for available themes, similar to ToolTypeScanner pattern.
 * Enables extensibility without Core modification.
 * 
 * TODO: Replace with annotation processor scanning later
 */
object ThemeScanner {
    
    /**
     * Scans and returns all available themes, in the order the interface settings and the README list them
     * 
     * @return Map<themeId, ThemeContract> where:
     *   - themeId: unique theme identifier (ex: "default", "retro", "dark")
     *   - ThemeContract: theme instance
     */
    fun scanForThemes(): Map<String, ThemeContract> {
        return mapOf(
            "cosy" to CosyTheme,
            "retro" to RetroTheme,
            "paper" to PaperTheme,
            "ink" to InkTheme,
            "metro" to MetroTheme,
            "swiss" to SwissTheme,
            "default" to DefaultTheme,
            "blueprint" to BlueprintTheme,
            "eink" to EinkTheme,
        )
    }
    
    /**
     * Gets a theme by its ID
     * 
     * @param themeId The theme identifier
     * @return The theme or null if not found
     */
    fun getTheme(themeId: String): ThemeContract? {
        return scanForThemes()[themeId]
    }
    
    /**
     * Gets the list of available theme IDs
     * 
     * @return List of theme identifiers
     */
    fun getAvailableThemeIds(): List<String> {
        return scanForThemes().keys.toList()
    }
    
    /**
     * The theme a new installation starts with, and the one drawn before the settings are read.
     * Not the Material theme, whose id is "default".
     */
    const val FIRST_THEME = "cosy"

    /** [FIRST_THEME]'s theme. */
    fun getDefaultTheme(): ThemeContract = scanForThemes().getValue(FIRST_THEME)
}