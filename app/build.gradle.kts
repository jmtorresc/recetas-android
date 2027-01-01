import groovy.json.JsonSlurper
import java.time.Duration
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localServer = "\"http://localhost:8001\""

android {
    namespace = "com.jamonete.coquus"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.jamonete.coquus"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "0.9.3"
        // Vuelta del inicio de sesión: com.jamonete.coquus:/oauth/callback (Api/README.md#oauth)
        manifestPlaceholders["appAuthRedirectScheme"] = "com.jamonete.coquus"
    }

    buildTypes {
        // La API de este equipo, con `adb reverse tcp:8001 tcp:8001`
        debug {
            buildConfigField("String", "SERVER", localServer)
        }
        // La API de producción. Sale sin firmar: la firma build-aux/build-apk.sh
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "SERVER", "\"https://recetas.jamonete.com\"")
        }
        // La de publicación (con R8), firmada con la clave de depuración y contra la API de este
        // equipo: para probar el código reducido en el emulador. No se distribuye
        create("qa") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            buildConfigField("String", "SERVER", localServer)
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // El idioma se elige en Ajustes del sistema → Idioma de la aplicación
        generateLocaleConfig = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // De las versiones avisa Dependabot
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
        // Subir targetSdk cambia comportamientos: se hace aparte y probándolo
        disable += "OldTargetApi"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Lint recorre también build/, donde KSP crea y borra ficheros temporales: si coinciden, falla
tasks.matching { it.name == "kspReleaseKotlin" || it.name == "kspQaKotlin" }.configureEach {
    mustRunAfter(tasks.matching { it.name.startsWith("lintAnalyzeDebug") })
}

tasks.withType<Test>().configureEach {
    // Tardan menos de un minuto: si una se queda esperando, que falle
    timeout = Duration.ofMinutes(4)
    maxParallelForks = 2
    // El contrato de la API, con el que se comparan los modelos (ContractTest)
    val contract = rootProject.layout.projectDirectory.file("../Api/openapi/v1.json").asFile
    inputs.file(contract).withPathSensitivity(PathSensitivity.NONE)
    systemProperty("recetas.contract", contract.path)
}

val ktlint = configurations.create("ktlint") {
    // Si se pudiera consumir, las pruebas la tomarían por la propia aplicación
    isCanBeConsumed = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
    }
}

fun registerKtlint(name: String, about: String, vararg options: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    description = about
    classpath = ktlint
    mainClass = "com.pinterest.ktlint.Main"
    workingDir = rootDir
    args(*options, "--relative", "app/src/**/*.kt", "**/*.kts", "!**/build/**")
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
}
registerKtlint("ktlintCheck", "Comprueba el formato de Kotlin.")
val ktlintFormat = registerKtlint("ktlintFormat", "Corrige el formato de Kotlin.", "--format")
tasks.named("ktlintCheck") { mustRunAfter(ktlintFormat) }

// Lo que de verdad va en el paquete de publicación: los módulos de `releaseRuntimeClasspath`, con
// los transitivos. `thirdPartyModules` los lista para el script, que escribe el inventario con sus
// licencias en `src/main/assets/third_party_licenses.json`; y `verifyThirdPartyLicenses`, antes
// de cualquier compilación, falla si ese inventario ya no corresponde a las dependencias.

abstract class ThirdPartyTask : DefaultTask() {
    @get:Input
    abstract val root: Property<ResolvedComponentResult>

    /** `grupo:artefacto:versión` de cada módulo externo del grafo, ordenados. */
    protected fun modules(): List<String> {
        val seen = mutableSetOf<ResolvedComponentResult>()
        val pending = ArrayDeque(listOf(root.get()))
        val found = sortedSetOf<String>()
        while (pending.isNotEmpty()) {
            val component = pending.removeFirst()
            if (!seen.add(component)) continue
            (component.id as? ModuleComponentIdentifier)?.let { found += "${it.group}:${it.module}:${it.version}" }
            component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { pending += it.selected }
        }
        return found.toList()
    }
}

abstract class ThirdPartyModules : ThirdPartyTask() {
    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun write() = output.get().asFile.writeText(modules().joinToString("\n", postfix = "\n"))
}

abstract class VerifyThirdPartyLicenses : ThirdPartyTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val inventory: RegularFileProperty

    @TaskAction
    fun verify() {
        val json = JsonSlurper().parse(inventory.get().asFile) as Map<*, *>
        val listed = (json["libraries"] as List<*>).flatMap {
            (it as Map<*, *>)["artifacts"] as List<*>
        }.map { it.toString() }.toSortedSet()
        val current = modules().toSortedSet()
        if (listed != current) {
            val missing = (current - listed).joinToString("\n") { "  + $it" }
            val stale = (listed - current).joinToString("\n") { "  - $it" }
            throw GradleException(
                "Las licencias de terceros no corresponden a las dependencias de publicación. " +
                    "Regenera el inventario con `python3 build-aux/licenses.py` y revisa la diferencia:\n" +
                    listOf(missing, stale).filter { it.isNotEmpty() }.joinToString("\n")
            )
        }
    }
}

val releaseGraph = provider { configurations.getByName("releaseRuntimeClasspath") }.flatMap { it.incoming.resolutionResult.rootComponent }

tasks.register<ThirdPartyModules>("thirdPartyModules") {
    description = "Lista los módulos del paquete de publicación para build-aux/licenses.py"
    root = releaseGraph
    output = layout.buildDirectory.file("third-party/modules.txt")
}

val verifyThirdPartyLicenses = tasks.register<VerifyThirdPartyLicenses>("verifyThirdPartyLicenses") {
    description = "Comprueba que el inventario de licencias de terceros corresponde a las dependencias"
    root = releaseGraph
    inventory = layout.projectDirectory.file("src/main/assets/third_party_licenses.json")
}

tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(verifyThirdPartyLicenses) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.adaptive.navigation.suite)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.appauth)
    implementation(libs.okhttp)
    implementation(libs.okhttp.coroutines)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)

    ktlint(libs.ktlint.cli)
}
