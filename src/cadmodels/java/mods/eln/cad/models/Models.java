package mods.eln.cad.models;

import java.util.List;
import java.util.function.Supplier;

/** The catalog's entries: each model class's models. */
final class Models {
    private Models() {
    }

    static final List<Supplier<List<NodeModel>>> NODES = List.of(Boiler::models, LargeBoiler::models, StillPot::models, CondenserCoil::models, Chimney::models, FlorentineFlask::models, PoleGear::models, CompactTurbine::models, Condenser::models, ElectricHeater::models,
        InlinePump::models, PipeHeater::models, AirBlower::models, PipeMixer::models, OilPump::models, SteamInjection::models, SubmersiblePump::models, Tank::models, TarSandSeparator::models, ShaftGas::models, ShaftMotor::models,
        ShaftParts::models, ShaftTurbines::models, PlantCondenser::models, HeatExchanger::models, SteamOven::models, SteamTurbine::models,
        Smelter::models, HeatFurnace::models, FuelHeater::models, ElectricalAnvil::models, CapacitorBank::models, Column::models, HandDrill::models, SignalProcessor::models, FieldLogger::models, TiltedTerminal::models,
        ComputerParts::models, WireDrawer::models, PipeBender::models, Macerator::models, Compressor::models, Magnetizer::models, PlateMachine::models, ResinCollector::models, CarbonBlackBurner::models, Desulfuriser::models, GroundRadar::models, SteamCracker::models, Polymeriser::models, MpptController::models, RobotParts::models, RobotModules::models, QuadBikeParts::models, TrailerParts::models, PowerPost::models);
    static final List<Supplier<List<BlockModel>>> BLOCKS = List.of(Converter::models, Headlamp::models, TankCartParts::blocks, Chimney::blocks, RobotParts::blocks, RobotModules::blocks);
}
