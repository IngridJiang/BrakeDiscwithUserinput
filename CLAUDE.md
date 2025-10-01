# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

TinyBrakeSVUM is a Vitruv Methodologist Template project demonstrating how to create a V-SUM (Virtual Single Underlying Model) with bidirectional consistency management for a brake disc model transformation system. This project showcases automatic geometric calculations, material-based weight estimation, and engineering rule enforcement through Vitruv reactions.

## Build Commands

```bash
# Build all modules (uses Maven wrapper)
./mvnw clean verify

# Run all tests
./mvnw test

# Build specific module
./mvnw -pl model clean install
./mvnw -pl consistency clean install
./mvnw -pl vsum test
```

## Architecture

### Module Structure

**model/** - EMF Ecore metamodels and generated Java code
- `model.ecore`: Defines BrakeSystem (root container), BrakeDiscSource with attributes:
  - diameter: EDouble (millimeters)
  - material: EString (cast iron, carbon ceramic, steel)
  - coolingVanes: EInt
  - thickness: EDouble (millimeters)
- `model2.ecore`: Defines BrakeRoot (root container), BrakeDiscTarget with attributes:
  - All BrakeDiscSource properties plus:
  - surfaceArea: EDouble (computed from diameter)
  - volume: EDouble (computed from surface area and thickness)
  - estimatedWeight: EDouble (computed from volume and material density)
  - additionalStiffness: EBoolean (true if thickness > 60mm)

**consistency/** - Consistency preservation rules using Vitruv reactions language
- `templateReactions.reactions`: Bidirectional transformation rules implementing brake disc model transformation
- Generated Java code in `mir.reactions.model2Model2` package

**viewtype/** - View-type definitions for VSUM access
- `ChangeTransformingViewType`: Abstract base class for change filtering
- Extends `IdentityMappingViewType` with filter registration/unregistration

**vsum/** - VSUM implementation and tests
- `VSUMExample.java`: Main VSUM setup and utility methods
- `VSUMExampleTest.java`: Comprehensive JUnit tests demonstrating VSUM usage patterns

### Key Consistency Reactions

All reactions defined in `consistency/templateReactions.reactions`:

1. **BrakeSystemInsertedAsRoot**: Creates BrakeRoot when BrakeSystem inserted as root element
2. **BrakeDiscInsertedIntoSystem**: Transforms BrakeDiscSource to BrakeDiscTarget with:
   - Property copying (diameter, material, coolingVanes, thickness)
   - Geometric calculations (surfaceArea = π × (diameter/2)², volume = surfaceArea × thickness)
   - Material-based weight calculation (density lookup: cast iron=7200, carbon ceramic=1600, steel=7800 kg/m³)
   - Engineering rule application (additionalStiffness = thickness > 60mm)
3. **BrakeDiscDiameterChanged**: Recalculates surfaceArea, volume, weight when diameter changes
4. **BrakeDiscThicknessChanged**: Recalculates volume, weight, and additionalStiffness when thickness changes
5. **BrakeDiscMaterialChanged**: Recalculates weight with new material density
6. **BrakeDiscCoolingVanesChanged**: Updates cooling vanes count
7. **BrakeDiscDeleted**: Removes corresponding BrakeDiscTarget and cleans up correspondences

### Metamodel Mapping

```
model.ecore (Source)        →    model2.ecore (Target)
─────────────────────────────────────────────────────────
BrakeSystem                 →    BrakeRoot
BrakeDiscSource             →    BrakeDiscTarget
  ├─ diameter               →      diameter (copied)
  ├─ material               →      material (copied)
  ├─ coolingVanes           →      coolingVanes (copied)
  ├─ thickness              →      thickness (copied)
  └─ (external input)       →      surfaceArea (calculated)
                            →      volume (calculated)
                            →      estimatedWeight (calculated)
                            →      additionalStiffness (rule-based)
```

## Transformation Logic

### Geometric Calculations
```java
// Surface area: π × (diameter/2)²
surfaceArea = Math.PI * (diameter / 2.0) * (diameter / 2.0)

// Volume: surface area × thickness
volume = surfaceArea * thickness

// Weight: volume × material density
density = getMaterialDensity(material) // kg/m³
volumeInM3 = volume / 1_000_000_000.0  // mm³ to m³
weightInKg = volumeInM3 * density
estimatedWeight = weightInKg * 1000.0  // kg to grams
```

### Material Density Lookup
- Cast Iron: 7200.0 kg/m³
- Carbon Ceramic: 1600.0 kg/m³
- Steel (default): 7800.0 kg/m³

### Engineering Rule
```java
additionalStiffness = thickness > 60.0  // millimeters
```

## Dependencies

- **Vitruv Framework 3.2.2**: Change propagation, views, reactions runtime
- **Vitruv Parent 3.3.1**: Build parent for Maven configuration
- **Eclipse EMF 2.40+**: Ecore models and XMI serialization
- **JUnit 5.13.4**: Testing framework

## Development Patterns

### Editing Metamodels
1. Open `.ecore` files in Eclipse with EMF plugin
2. Make changes to metamodel structure
3. Right-click `.genmodel` → "Reload..." to sync with ecore changes
4. Generate model code via genmodel
5. Run `./mvnw clean verify` to build with generated code

### Writing Reactions
Reactions use the Vitruv reactions DSL with inline calculations:

```java
reaction BrakeDiscInsertedIntoSystem {
    after element model::BrakeDiscSource inserted in model::BrakeSystem[brakeDiscs]
    call createAndTransformBrakeDisc(affectedEObject, newValue)
}

routine createAndTransformBrakeDisc(model::BrakeSystem system, model::BrakeDiscSource sourceDisc) {
    match {
        require absence of model2::BrakeDiscTarget corresponding to sourceDisc
        val mRoot = retrieve model2::BrakeRoot corresponding to system
    }
    create {
        val targetDisc = new model2::BrakeDiscTarget
    }
    update {
        // Copy properties
        targetDisc.diameter = sourceDisc.diameter
        targetDisc.material = sourceDisc.material

        // Calculate geometry
        val radius = sourceDisc.diameter / 2.0
        val surfaceArea = Math.PI * radius * radius
        targetDisc.surfaceArea = surfaceArea
        targetDisc.volume = surfaceArea * sourceDisc.thickness

        // Apply engineering rules
        targetDisc.additionalStiffness = sourceDisc.thickness > 60.0

        mRoot.brakeDiscs.add(targetDisc)
        addCorrespondenceBetween(sourceDisc, targetDisc)
    }
}
```

### Testing VSUM Changes
Tests follow this pattern:
1. Create VSUM with `createDefaultVirtualModel(tempDir)`
2. Add BrakeSystem root with `addBrakeSystem(vsum, tempDir)`
3. Add brake discs with `addBrakeDisc(vsum, diameter, material, coolingVanes, thickness)`
4. Modify properties using `modifyView()` helper
5. Assert transformations using `assertView()` helper
6. Check root objects with `getDefaultView(vsum, List.of(Class...)).getRootObjects()`

## Key Classes and Methods

**VSUMExample.java**:
- `createDefaultVirtualModel()`: Initialize VSUM with reactions and view types
- `addBrakeSystem(VirtualModel, Path)`: Create and persist BrakeSystem root element
- `addBrakeDisc(VirtualModel, diameter, material, coolingVanes, thickness)`: Add BrakeDiscSource
- `getDefaultView(VirtualModel)`: Retrieve view for specific types
- `modifyView(View, Consumer)`: Modify and commit view changes

**VSUMExampleTest.java**:
- `reloadEmptyVirtualModel()`: Test VSUM persistence and reload
- `reloadFilledVirtualModel()`: Test reload with changes
- `brakeSystemInsertionAndPropagationTest()`: Test BrakeSystem→BrakeRoot propagation
- `insertBrakeDiscWithThicknessAboveThreshold()`: Test stiffness rule (thickness > 60mm → true)
- `insertBrakeDiscWithThicknessBelowThreshold()`: Test stiffness rule (thickness < 60mm → false)
- `verifyGeometricCalculations()`: Test surfaceArea, volume, weight calculations
- `changeDiameterRecalculatesGeometry()`: Test property change propagation
- `changeThicknessRecalculatesStiffness()`: Test thickness threshold rule update
- `changeMaterialRecalculatesWeight()`: Test material density lookup (steel vs carbon ceramic)
- `deleteBrakeDiscRemovesTarget()`: Test deletion propagation

## Common Tasks

### Add New Brake Disc Property
1. Edit `model/src/main/ecore/model.ecore` - add attribute to BrakeDiscSource
2. Edit `model/src/main/ecore/model2.ecore` - add corresponding attribute to BrakeDiscTarget
3. Update genmodels and regenerate: `./mvnw -pl model clean install`
4. Update `createAndTransformBrakeDisc` routine in reactions to copy/calculate new property
5. Add reaction for property changes if needed
6. Build: `./mvnw -pl consistency clean install`
7. Add test case in `VSUMExampleTest.java`

### Modify Transformation Calculation
1. Edit `consistency/src/main/reactions/.../templateReactions.reactions`
2. Update calculation logic in relevant routine (e.g., `createAndTransformBrakeDisc`)
3. Build: `./mvnw -pl consistency clean install`
4. Update/add test case to verify new calculation

### Run Specific Test
```bash
./mvnw -pl vsum test -Dtest=VSUMExampleTest#insertBrakeDiscWithThicknessAboveThreshold
```

## Example: Adding Brake Disc
```java
// In application code:
BrakeDiscSource disc = ModelFactory.eINSTANCE.createBrakeDiscSource();
disc.setDiameter(300.0);        // 300mm diameter
disc.setMaterial("cast iron");  // Material type
disc.setCoolingVanes(12);       // Number of vanes
disc.setThickness(65.0);        // 65mm thickness

brakeSystem.getBrakeDiscs().add(disc);
// Reactions automatically create BrakeDiscTarget with:
// - surfaceArea ≈ 70,685.83 mm²
// - volume ≈ 4,594,579.0 mm³
// - estimatedWeight ≈ 33,081.36 g (using cast iron density 7200 kg/m³)
// - additionalStiffness = true (65.0 > 60.0)
```

## Test Results

All 10 tests passing:
- ✅ `reloadEmptyVirtualModel` - VSUM persistence
- ✅ `reloadFilledVirtualModel` - Reload with data
- ✅ `brakeSystemInsertionAndPropagationTest` - Root element propagation
- ✅ `insertBrakeDiscWithThicknessAboveThreshold` - Stiffness rule (thick disc)
- ✅ `insertBrakeDiscWithThicknessBelowThreshold` - Stiffness rule (thin disc)
- ✅ `verifyGeometricCalculations` - Surface area, volume, weight
- ✅ `changeDiameterRecalculatesGeometry` - Diameter change propagation
- ✅ `changeThicknessRecalculatesStiffness` - Thickness change with rule update
- ✅ `changeMaterialRecalculatesWeight` - Material change with density lookup
- ✅ `deleteBrakeDiscRemovesTarget` - Deletion propagation

## Useful Links

- Vitruv Build Parent: https://github.com/vitruv-tools/Maven-Build-Parent/blob/main/readme.md
- Vitruv EMF Template: https://github.com/vitruv-tools/EMF-Template/blob/main/readme.md
- Vitruv Wiki: https://github.com/vitruv-tools/.github/wiki
- EMF Tutorial: https://www.vogella.com/tutorials/EclipseEMF/article.html
