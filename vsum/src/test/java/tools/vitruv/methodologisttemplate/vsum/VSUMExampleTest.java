package tools.vitruv.methodologisttemplate.vsum;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import mir.reactions.model2Model2.Model2Model2ChangePropagationSpecification;
import tools.vitruv.change.propagation.ChangePropagationMode;
import tools.vitruv.change.testutils.TestUserInteraction;
import tools.vitruv.framework.views.CommittableView;
import tools.vitruv.framework.views.View;
import tools.vitruv.framework.views.ViewTypeFactory;
import tools.vitruv.framework.vsum.VirtualModel;
import tools.vitruv.framework.vsum.VirtualModelBuilder;
import tools.vitruv.framework.vsum.internal.InternalVirtualModel;
import tools.vitruv.methodologisttemplate.model.model.BrakeSystem;
import tools.vitruv.methodologisttemplate.model.model.ModelFactory;
import tools.vitruv.methodologisttemplate.model.model2.BrakeRoot;

/**
 * This class provides example tests demonstrating VSUM usage with the brake disc model.
 */
public class VSUMExampleTest {

  @BeforeAll
  static void setup() {
    Resource.Factory.Registry.INSTANCE.getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
  }

  @Test
  void reloadEmptyVirtualModel(@TempDir Path tempDir) {
    InternalVirtualModel vsum = createDefaultVirtualModel(tempDir);
    vsum.dispose();
    vsum = createDefaultVirtualModel(tempDir);
  }

  @Test
  void reloadFilledVirtualModel(@TempDir Path tempDir) {
    InternalVirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    vsum.dispose();
    vsum = createDefaultVirtualModel(tempDir);
    // Assert that the reloaded virtual model contains the changes we made before disposing it
    Assertions.assertEquals(1, getDefaultView(vsum, List.of(BrakeSystem.class)).getRootObjects().size());
    Assertions.assertEquals(1, getDefaultView(vsum, List.of(BrakeRoot.class)).getRootObjects().size());
  }

  @Test
  void brakeSystemInsertionAndPropagationTest(@TempDir Path tempDir) {
    VirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    // assert that the directly added BrakeSystem is present
    Assertions.assertEquals(1, getDefaultView(vsum, List.of(BrakeSystem.class)).getRootObjects().size());
    // as well as the BrakeRoot that should be created by the Reactions
    Assertions.assertEquals(1, getDefaultView(vsum, List.of(BrakeRoot.class)).getRootObjects().size());
  }

  @Test
  void insertBrakeDiscWithThicknessAboveThreshold(@TempDir Path tempDir) {
    VirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "cast iron", 12, 65.0); // thickness > 60mm

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(BrakeSystem.class, BrakeRoot.class)), (View v) -> {
      // Verify brake disc was added to source
      var brakeSystem = v.getRootObjects(BrakeSystem.class).iterator().next();
      if (brakeSystem.getBrakeDiscs().size() != 1) return false;

      var sourceDisc = brakeSystem.getBrakeDiscs().get(0);
      if (sourceDisc.getDiameter() != 300.0) return false;
      if (!sourceDisc.getMaterial().equals("cast iron")) return false;
      if (sourceDisc.getThickness() != 65.0) return false;

      // Verify target disc was created with correct calculations
      var brakeRoot = v.getRootObjects(BrakeRoot.class).iterator().next();
      if (brakeRoot.getBrakeDiscs().size() != 1) return false;

      var targetDisc = brakeRoot.getBrakeDiscs().get(0);
      // Check additionalStiffness is true because thickness > 60mm
      return targetDisc.isAdditionalStiffness();
    }));
  }

  @Test
  void insertBrakeDiscWithThicknessBelowThreshold(@TempDir Path tempDir) {
    VirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 280.0, "carbon ceramic", 8, 12.0); // thickness < 60mm

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(BrakeRoot.class)), (View v) -> {
      var brakeRoot = v.getRootObjects(BrakeRoot.class).iterator().next();
      if (brakeRoot.getBrakeDiscs().size() != 1) return false;

      var targetDisc = brakeRoot.getBrakeDiscs().get(0);
      // Check additionalStiffness is false because thickness < 60mm
      return !targetDisc.isAdditionalStiffness();
    }));
  }

  @Test
  void verifyGeometricCalculations(@TempDir Path tempDir) {
    VirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 20.0);

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(BrakeRoot.class)), (View v) -> {
      var brakeRoot = v.getRootObjects(BrakeRoot.class).iterator().next();
      var targetDisc = brakeRoot.getBrakeDiscs().get(0);

      // Verify properties were copied
      if (targetDisc.getDiameter() != 300.0) return false;
      if (!targetDisc.getMaterial().equals("steel")) return false;
      if (targetDisc.getCoolingVanes() != 10) return false;
      if (targetDisc.getThickness() != 20.0) return false;

      // Verify geometric calculations
      // Surface area = π * (diameter/2)² = π * 150² ≈ 70685.83
      double expectedSurfaceArea = Math.PI * 150.0 * 150.0;
      if (Math.abs(targetDisc.getSurfaceArea() - expectedSurfaceArea) > 0.01) return false;

      // Volume = surfaceArea * thickness
      double expectedVolume = expectedSurfaceArea * 20.0;
      if (Math.abs(targetDisc.getVolume() - expectedVolume) > 0.01) return false;

      // Weight should be calculated based on steel density (7800 kg/m³)
      return targetDisc.getEstimatedWeight() > 0;
    }));
  }

  @Test
  void changeDiameterRecalculatesGeometry(@TempDir Path tempDir) {
    VirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 20.0);

    // Change diameter
    modifyView(getDefaultView(vsum, List.of(BrakeSystem.class)).withChangeDerivingTrait(), (CommittableView v) -> {
      v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().get(0).setDiameter(350.0);
    });

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(BrakeRoot.class)), (View v) -> {
      var targetDisc = v.getRootObjects(BrakeRoot.class).iterator().next().getBrakeDiscs().get(0);
      // Diameter should be updated
      if (targetDisc.getDiameter() != 350.0) return false;

      // Surface area should be recalculated for new diameter
      double expectedSurfaceArea = Math.PI * 175.0 * 175.0;
      return Math.abs(targetDisc.getSurfaceArea() - expectedSurfaceArea) < 0.01;
    }));
  }

  @Test
  void changeThicknessRecalculatesStiffness(@TempDir Path tempDir) {
    VirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 55.0); // Initially < 60mm

    // Change thickness to above threshold
    modifyView(getDefaultView(vsum, List.of(BrakeSystem.class)).withChangeDerivingTrait(), (CommittableView v) -> {
      v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().get(0).setThickness(65.0);
    });

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(BrakeRoot.class)), (View v) -> {
      var targetDisc = v.getRootObjects(BrakeRoot.class).iterator().next().getBrakeDiscs().get(0);
      // Thickness should be updated and additional stiffness should now be true
      return targetDisc.getThickness() == 65.0 && targetDisc.isAdditionalStiffness();
    }));
  }

  @Test
  void changeMaterialRecalculatesWeight(@TempDir Path tempDir) {
    VirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 20.0);

    double initialWeight = getDefaultView(vsum, List.of(BrakeRoot.class))
        .getRootObjects(BrakeRoot.class).iterator().next()
        .getBrakeDiscs().get(0).getEstimatedWeight();

    // Change material to carbon ceramic (lighter)
    modifyView(getDefaultView(vsum, List.of(BrakeSystem.class)).withChangeDerivingTrait(), (CommittableView v) -> {
      v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().get(0).setMaterial("carbon ceramic");
    });

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(BrakeRoot.class)), (View v) -> {
      var targetDisc = v.getRootObjects(BrakeRoot.class).iterator().next().getBrakeDiscs().get(0);
      // Material should be updated
      if (!targetDisc.getMaterial().equals("carbon ceramic")) return false;

      // Weight should be lighter than steel (carbon ceramic density = 1600 vs steel = 7800)
      return targetDisc.getEstimatedWeight() < initialWeight;
    }));
  }

  @Test
  void deleteBrakeDiscRemovesTarget(@TempDir Path tempDir) {
    VirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 20.0);

    // Delete the brake disc
    modifyView(getDefaultView(vsum, List.of(BrakeSystem.class)).withChangeDerivingTrait(), (CommittableView v) -> {
      v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().remove(0);
    });

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(BrakeSystem.class, BrakeRoot.class)), (View v) -> {
      // Verify both source and target are empty
      return v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().isEmpty()
          && v.getRootObjects(BrakeRoot.class).iterator().next().getBrakeDiscs().isEmpty();
    }));
  }

  private void addBrakeSystem(VirtualModel vsum, Path projectPath) {
    CommittableView view = getDefaultView(vsum, List.of(BrakeSystem.class)).withChangeDerivingTrait();
    modifyView(view, (CommittableView v) -> {
      v.registerRoot(
          ModelFactory.eINSTANCE.createBrakeSystem(),
          URI.createFileURI(projectPath.toString() + "/brake_source.model"));
    });
  }

  private void addBrakeDisc(VirtualModel vsum, double diameter, String material, int coolingVanes, double thickness) {
    CommittableView view = getDefaultView(vsum, List.of(BrakeSystem.class)).withChangeDerivingTrait();
    modifyView(view, (CommittableView v) -> {
      var brakeDisc = ModelFactory.eINSTANCE.createBrakeDiscSource();
      brakeDisc.setDiameter(diameter);
      brakeDisc.setMaterial(material);
      brakeDisc.setCoolingVanes(coolingVanes);
      brakeDisc.setThickness(thickness);
      v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().add(brakeDisc);
    });
  }

  private InternalVirtualModel createDefaultVirtualModel(Path projectPath) {
    InternalVirtualModel model = new VirtualModelBuilder()
        .withStorageFolder(projectPath)
        .withUserInteractorForResultProvider(new TestUserInteraction.ResultProvider(new TestUserInteraction()))
        .withChangePropagationSpecifications(new Model2Model2ChangePropagationSpecification())
        .buildAndInitialize();
    model.setChangePropagationMode(ChangePropagationMode.TRANSITIVE_CYCLIC);
    return model;
  }

  private View getDefaultView(VirtualModel vsum, Collection<Class<?>> rootTypes) {
    var selector = vsum.createSelector(ViewTypeFactory.createIdentityMappingViewType("default"));
    selector.getSelectableElements().stream()
        .filter(element -> rootTypes.stream().anyMatch(it -> it.isInstance(element)))
        .forEach(it -> selector.setSelected(it, true));
    return selector.createView();
  }

  private void modifyView(CommittableView view, Consumer<CommittableView> modificationFunction) {
    modificationFunction.accept(view);
    view.commitChanges();
  }

  private boolean assertView(View view, Function<View, Boolean> viewAssertionFunction) {
    return viewAssertionFunction.apply(view);
  }
}
