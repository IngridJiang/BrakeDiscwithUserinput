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
import tools.vitruv.methodologisttemplate.model.model2.ControlSystem;

/**
 * Tests demonstrating VSUM usage with the Physical Design ↔ ABS/Software Control models.
 * The source model (brakedesign.ecore) captures brake system geometry; the target model
 * (abscontrol.ecore) holds only computed ABS control parameters — no copies of physical specs.
 *
 * Profile dialog: continuous integer -1 to 100 (freeText).
 *   < 0  → skip (no AxleControlUnit created)
 *   0-33 → off_road (multiplier 0.70)
 *   34-66 → comfort (multiplier 0.85)
 *   67-100 → sport (multiplier 1.20)
 *
 * Calibration dialog: continuous integer 0 to 100 (freeText).
 *   0-32  → conservative (offset -0.5)
 *   33-66 → standard     (offset  0.0)
 *   67-100 → track       (offset +0.5)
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
    Assertions.assertEquals(1, getDefaultView(vsum, List.of(BrakeSystem.class)).getRootObjects().size());
    Assertions.assertEquals(1, getDefaultView(vsum, List.of(ControlSystem.class)).getRootObjects().size());
  }

  @Test
  void brakeSystemInsertionAndPropagationTest(@TempDir Path tempDir) {
    VirtualModel vsum = createDefaultVirtualModel(tempDir);
    addBrakeSystem(vsum, tempDir);
    // assert that the directly added BrakeSystem is present
    Assertions.assertEquals(1, getDefaultView(vsum, List.of(BrakeSystem.class)).getRootObjects().size());
    // as well as the ControlSystem that should be created by the Reactions
    Assertions.assertEquals(1, getDefaultView(vsum, List.of(ControlSystem.class)).getRootObjects().size());
  }

  @Test
  void insertSportBrakeDiscComputesAbsThreshold(@TempDir Path tempDir) {
    // Sport profile: aggressiveness >= 67 → multiplier 1.20
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("75"); // profile: 75 → sport (67-100)
    userInteractor.addNextTextInput("50"); // calibration: 50 → standard (33-66)
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 12, 30.0);

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(BrakeSystem.class, ControlSystem.class)), (View v) -> {
      var brakeSystem = v.getRootObjects(BrakeSystem.class).iterator().next();
      if (brakeSystem.getBrakeDiscs().size() != 1) return false;
      if (brakeSystem.getBrakeDiscs().get(0).getDiameter() != 300.0) return false;

      var controlSystem = v.getRootObjects(ControlSystem.class).iterator().next();
      if (controlSystem.getAxleUnits().size() != 1) return false;

      var axleUnit = controlSystem.getAxleUnits().get(0);
      if (!"sport".equals(axleUnit.getControlProfile())) return false;
      double expectedThreshold = (300.0 / 50.0) * 1.20;
      return Math.abs(axleUnit.getAbsDecelThreshold() - expectedThreshold) < 0.001;
    }));
  }

  @Test
  void insertComfortBrakeDiscComputesLowerThreshold(@TempDir Path tempDir) {
    // Comfort profile: aggressiveness 34–66 → multiplier 0.85 < sport's 1.20
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("50"); // profile: 50 → comfort (34-66)
    userInteractor.addNextTextInput("50"); // calibration: 50 → standard (33-66)
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "cast iron", 8, 20.0);

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(ControlSystem.class)), (View v) -> {
      var controlSystem = v.getRootObjects(ControlSystem.class).iterator().next();
      if (controlSystem.getAxleUnits().size() != 1) return false;

      var axleUnit = controlSystem.getAxleUnits().get(0);
      if (!"comfort".equals(axleUnit.getControlProfile())) return false;
      double sportThreshold = (300.0 / 50.0) * 1.20;
      return axleUnit.getAbsDecelThreshold() < sportThreshold;
    }));
  }

  @Test
  void verifyControlParameterCalculations(@TempDir Path tempDir) {
    // Sport + standard calibration; steel μ=0.30; offset=0.0
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("75"); // profile: 75 → sport (67-100)
    userInteractor.addNextTextInput("50"); // calibration: 50 → standard (offset=0.0)
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 30.0);

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(ControlSystem.class)), (View v) -> {
      var axleUnit = v.getRootObjects(ControlSystem.class).iterator().next().getAxleUnits().get(0);

      // absDecelThreshold = (300/50) * 1.20 = 7.2
      double expectedThreshold = (300.0 / 50.0) * 1.20;
      if (Math.abs(axleUnit.getAbsDecelThreshold() - expectedThreshold) > 0.001) return false;

      // maxBrakingTorque = 0.30 * 15000 * (300/2) / 1000 = 675.0
      double expectedTorque = 0.30 * 15000.0 * (300.0 / 2.0) / 1000.0;
      if (Math.abs(axleUnit.getMaxBrakingTorque() - expectedTorque) > 0.001) return false;

      // effectiveBrakeGain = absDecelThreshold + calibrationOffset (0.0)
      double expectedGain = expectedThreshold + 0.0;
      return Math.abs(axleUnit.getEffectiveBrakeGain() - expectedGain) < 0.001;
    }));
  }

  @Test
  void changeDiameterUpdatesAbsThreshold(@TempDir Path tempDir) {
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("75"); // profile: 75 → sport
    userInteractor.addNextTextInput("50"); // calibration: 50 → standard
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 30.0);

    // Change diameter from 300 → 350
    modifyView(getDefaultView(vsum, List.of(BrakeSystem.class)).withChangeDerivingTrait(), (CommittableView v) -> {
      v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().get(0).setDiameter(350.0);
    });

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(ControlSystem.class)), (View v) -> {
      var axleUnit = v.getRootObjects(ControlSystem.class).iterator().next().getAxleUnits().get(0);
      // absDecelThreshold = (350/50) * 1.20 = 8.4
      double expectedThreshold = (350.0 / 50.0) * 1.20;
      return Math.abs(axleUnit.getAbsDecelThreshold() - expectedThreshold) < 0.001;
    }));
  }

  @Test
  void changeMaterialUpdatesBrakingTorque(@TempDir Path tempDir) {
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("75"); // profile: 75 → sport
    userInteractor.addNextTextInput("50"); // calibration: 50 → standard
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 30.0);

    double initialTorque = getDefaultView(vsum, List.of(ControlSystem.class))
        .getRootObjects(ControlSystem.class).iterator().next()
        .getAxleUnits().get(0).getMaxBrakingTorque();

    // Change material: steel μ=0.30 → carbon ceramic μ=0.45 (higher torque)
    modifyView(getDefaultView(vsum, List.of(BrakeSystem.class)).withChangeDerivingTrait(), (CommittableView v) -> {
      v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().get(0).setMaterial("carbon ceramic");
    });

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(ControlSystem.class)), (View v) -> {
      var axleUnit = v.getRootObjects(ControlSystem.class).iterator().next().getAxleUnits().get(0);
      // carbon ceramic μ=0.45 > steel μ=0.30, so maxBrakingTorque should increase
      return axleUnit.getMaxBrakingTorque() > initialTorque;
    }));
  }

  @Test
  void deleteBrakeDiscRemovesAxleUnit(@TempDir Path tempDir) {
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("75"); // profile: 75 → sport
    userInteractor.addNextTextInput("50"); // calibration: 50 → standard
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 30.0);

    modifyView(getDefaultView(vsum, List.of(BrakeSystem.class)).withChangeDerivingTrait(), (CommittableView v) -> {
      v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().remove(0);
    });

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(BrakeSystem.class, ControlSystem.class)), (View v) -> {
      return v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().isEmpty()
          && v.getRootObjects(ControlSystem.class).iterator().next().getAxleUnits().isEmpty();
    }));
  }

  @Test
  void skipChoiceCreatesNoTarget(@TempDir Path tempDir) {
    // Skip: aggressiveness < 0 — no calibration dialog shown
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("-1"); // profile: -1 → skip (< 0)
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "steel", 10, 30.0);

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(ControlSystem.class)), (View v) -> {
      var controlSystem = v.getRootObjects(ControlSystem.class).iterator().next();
      return controlSystem.getAxleUnits().isEmpty();
    }));
  }

  @Test
  void insertTrackCalibrationAddsOffset(@TempDir Path tempDir) {
    // Sport + track calibration: calibrationOffset = +0.5
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("75"); // profile: 75 → sport (67-100)
    userInteractor.addNextTextInput("80"); // calibration: 80 → track (67-100, offset=+0.5)
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 280.0, "carbon ceramic", 8, 30.0);

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(ControlSystem.class)), (View v) -> {
      var axleUnit = v.getRootObjects(ControlSystem.class).iterator().next().getAxleUnits().get(0);
      if (!"sport".equals(axleUnit.getControlProfile())) return false;
      if (Math.abs(axleUnit.getCalibrationOffset() - 0.5) > 0.001) return false;
      double expectedGain = axleUnit.getAbsDecelThreshold() + 0.5;
      return Math.abs(axleUnit.getEffectiveBrakeGain() - expectedGain) < 0.001;
    }));
  }

  @Test
  void insertOffRoadProfileReducesThreshold(@TempDir Path tempDir) {
    // Off-road: aggressiveness 0–33 → multiplier 0.70 → lower threshold than sport's 1.20
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("10"); // profile: 10 → off_road (0-33)
    userInteractor.addNextTextInput("50"); // calibration: 50 → standard (33-66)
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 350.0, "steel", 24, 30.0);

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(ControlSystem.class)), (View v) -> {
      var axleUnit = v.getRootObjects(ControlSystem.class).iterator().next().getAxleUnits().get(0);
      if (!"off_road".equals(axleUnit.getControlProfile())) return false;
      double sportThreshold = (350.0 / 50.0) * 1.20;
      return axleUnit.getAbsDecelThreshold() < sportThreshold;
    }));
  }

  @Test
  void insertBrakeDiscCarbonCeramicHasHigherTorque(@TempDir Path tempDir) {
    // carbon ceramic μ=0.45 vs cast iron μ=0.35 → higher maxBrakingTorque
    var userInteractor = new TestUserInteraction();
    userInteractor.addNextTextInput("75"); // profile: 75 → sport (67-100)
    userInteractor.addNextTextInput("50"); // calibration: 50 → standard (33-66)
    VirtualModel vsum = createDefaultVirtualModel(tempDir, userInteractor);
    addBrakeSystem(vsum, tempDir);
    addBrakeDisc(vsum, 300.0, "carbon ceramic", 10, 30.0);

    Assertions.assertTrue(assertView(getDefaultView(vsum, List.of(ControlSystem.class)), (View v) -> {
      var axleUnit = v.getRootObjects(ControlSystem.class).iterator().next().getAxleUnits().get(0);
      double expectedCarbonTorque = 0.45 * 15000.0 * (300.0 / 2.0) / 1000.0;
      double castIronTorque = 0.35 * 15000.0 * (300.0 / 2.0) / 1000.0;
      return Math.abs(axleUnit.getMaxBrakingTorque() - expectedCarbonTorque) < 0.001
          && axleUnit.getMaxBrakingTorque() > castIronTorque;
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
      var brakeDisc = ModelFactory.eINSTANCE.createBrakeDisc();
      brakeDisc.setDiameter(diameter);
      brakeDisc.setMaterial(material);
      brakeDisc.setCoolingVanes(coolingVanes);
      brakeDisc.setThickness(thickness);
      v.getRootObjects(BrakeSystem.class).iterator().next().getBrakeDiscs().add(brakeDisc);
    });
  }

  private InternalVirtualModel createDefaultVirtualModel(Path projectPath) {
    return createDefaultVirtualModel(projectPath, new TestUserInteraction());
  }

  private InternalVirtualModel createDefaultVirtualModel(Path projectPath, TestUserInteraction userInteractor) {
    InternalVirtualModel model = new VirtualModelBuilder()
        .withStorageFolder(projectPath)
        .withUserInteractorForResultProvider(new TestUserInteraction.ResultProvider(userInteractor))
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
