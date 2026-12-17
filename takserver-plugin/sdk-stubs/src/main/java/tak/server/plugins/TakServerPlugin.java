// Compile-only stand-in for the TAK Server Plugin SDK type of the same name. Only the
// members this plugin uses are declared. Never packaged; TAK Server supplies the real one.
package tak.server.plugins;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE})
public @interface TakServerPlugin {
    String name() default "";
    String description() default "";
}
